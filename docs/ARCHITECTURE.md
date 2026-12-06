# 架构说明

## 1. 设计约束

1. **绝不阻塞 Minecraft 主线程**：网络、文件 IO、哈希、日志切片、上传都在后台线程；
   主线程只做"投递事件 + 读内存快照 + 调用 ReplayMod 标记"。
2. **ReplayMod 只有一个出口**：`replay/ReplayAdapter` 是唯一下层入口，其他包不得引用 ReplayMod 类。
   ReplayMod 缺失/版本不匹配时，其余能力（日志、任务、上传）仍可运行并给出可诊断状态。
3. **证据不可伪造**：起点/终点不完整 → `captureQuality = PARTIAL`，不冒充完整证据。
4. **任务隔离**：每场比赛一个独立 `MatchTask` 与独立 `.mcpr`，互不覆盖。
5. **崩溃可恢复**：任务状态全部落盘，重启按状态机续跑；失败任务不静默丢弃，本地证据不删除。

## 2. 模块划分（已实现）

| 包 | 职责 | 关键类 |
| --- | --- | --- |
| `auth` | OAuth 2.0 Authorization Code + PKCE(S256) + 本机 loopback 回调 + state 校验；设备授权换 Device Token；静默续期 | `Pkce` `LoopbackServer` `TokenStore` `Token` `AuthManager` |
| `api` | REST 客户端：Bearer Device Token、统一超时、错误码 → 可重试/需授权 | `XBedApi` `HttpXBedApi` `ApiException` |
| `lifecycle` | 增量拉取赛事事件（cursor 落盘）、失败退避、只在有会话且已授权时轮询 | `EventPoller` `CursorStore` `MatchEvent` |
| `match` | 比赛状态机：把事件翻译成 ReplayMod 标记与本地任务；断线后绑定切片 | `MatchManager` `MatchTask` `Scheduler` |
| `replay` | ReplayMod 适配（反射探测 + 守卫）、产物发现与校验、等待后处理完成 | `ReplayAdapter` `ReplayModAdapter` `ReplayMarkers` `ReplayOutputs` |
| `evidence` | 日志偏移量切片（比赛窗口内新增内容）、轮转/截断判定 | `LogCollector` |
| `upload` | 串行上传队列、幂等键、SHA-256、指数退避、崩溃恢复 | `UploadQueue` `RetryPolicy` |
| `storage` | 任务持久化（原子写 JSON，损坏文件隔离为 `.corrupt`） | `TaskStore` |
| `ui` | 设置界面（授权/上传/HUD/日志授权）+ 常驻 HUD + Forge Config 入口 | `GuiXBedConfig` `HudRenderer` `XBedGuiFactory` |
| `util` | 无 Minecraft 依赖的工具：原子写/哈希/JSON/HTTP/日志 | `Io` `Json` `Http` `Logs` |
| 根 | 装配与 Forge 接线、无人值守验证模式 | `XBedRuntime` `XBedClient` `TestMode` |

依赖方向：`ui` → `match` → (`replay`, `evidence`, `upload`, `storage`) → `api`/`auth` → `util`。
`replay` 是唯一可能出现 ReplayMod 类的包（且也是反射，不编译期依赖）。

## 3. 比赛状态机

`MatchManager` 内部状态（对外暴露给 HUD）：

```
DISCONNECTED
 └─(ClientConnectedToServer)→ IN_SERVER → WAITING_MATCH
      └─(match_start)→ RECORDING
            ├─(match_end)→ CUTTING（等 ReplayMod 后处理）
            ├─(match_abort)→ CUTTING（PARTIAL）
            └─(下一个 match_start)→ 上一场收尾(PARTIAL) + 开新场
      └─(断线)→ CUTTING（等切片）→ UPLOADING → DISCONNECTED
```

要点：

- 状态跃迁**只由 XBed 生命周期事件**驱动，不用聊天/画面/本地时间猜测。
- 进服立刻 `START_CUT@0`：大厅内容永远不进证据。
- `match_end` 立刻 `START_CUT`：比赛外内容被剪掉。
- 上一场未收到 `match_end` 就来了 `match_start` → 上一场按 `PARTIAL` 收尾，绝不混场。

### 3.1 标记轨迹（三场连续比赛）

```
进服             START_CUT @0
M1 开始          END_CUT
M1 结束          START_CUT @t1
M2 开始          SPLIT @(t1+1) → END_CUT
M2 结束          START_CUT @t2
M3 开始          SPLIT @(t2+1) → END_CUT
M3 结束          START_CUT @t3
断线             （ReplayMod 收尾补最后一段）
```

`SPLIT@t+1` 与官方 `GuiRecordingControls` 一致：ReplayMod 的 markers 存在 `HashSet` 里、
读回只按 `time` 排序，同毫秒顺序未定义，因此必须与 `END_CUT` 至少差 1 ms。
详见 [REPLAYMOD-COMPAT.md](REPLAYMOD-COMPAT.md)。

### 3.2 切片 → 任务的绑定

ReplayMod 后处理是**断线之后异步**完成的，且只产出文件、不回调。因此：

1. 进服时对 `replay_recordings/recording/` 做一次文件名快照（基线）。
2. 断线后后台线程 `ReplayOutputs.awaitNew(...)`：差集 + 大小稳定 + `metaData.json` 可解析。
3. 按 `_0/_1/_2` 数字后缀排序，与本次会话的任务**按发生顺序**一一绑定。
4. 数量不足时，多出来的任务标记 `NO_OUTPUT`（而不是把别人的回放挂上去）。
5. 每份 `.mcpr` 校验通过才置 `READY`，并计算 SHA-256。

## 4. 线程模型

| 线程 | 职责 |
| --- | --- |
| Minecraft 主线程 | Mod 生命周期、UI/HUD、ReplayMod `addMarker`、事件分发 |
| `xbed-events` | 轮询赛事事件（5 s，失败指数退避 2 s→60 s） |
| `xbed-auth` | OAuth 回调等待与换 token（最长 180 s） |
| `xbed-match-io` | 断线后等待切片、绑定任务、写日志切片 |
| `xbed-upload` / `xbed-upload-tick` | 上传调度与串行上传 |
| ReplayMod 自身线程 | 录包写入与后处理（不在本 Mod 控制范围内，只等待结果） |

跨线程只通过 `Minecraft.addScheduledTask`（回主线程）与不可变/同步快照传递状态。

## 5. 本地数据布局

```
<gameDir>/xbed/
├── config.json              # 配置（地址默认留空）
├── auth/token.json          # 设备令牌（Unix 600）
├── tasks/<matchId>.json     # 每场比赛任务与上传状态
├── evidence/<matchId>.log   # 日志切片（需显式授权）
└── cursor.json              # 事件游标

<gameDir>/replay_recordings/
├── recording/<name>_N.mcpr  # ReplayMod 产出的比赛切片（上传对象）
└── raw/<name>.mcpr          # 整场原始录制（含大厅，永不上传）
```

## 6. 失败与降级

| 场景 | 行为 |
| --- | --- |
| ReplayMod 缺失/版本不符 | `probe().usable()==false`，HUD 报错，不录制、不产生任务 |
| 未授权 / 令牌失效 | 不轮询、不上传；任务保留在本地等重新授权 |
| 日志文件轮转 | 该场日志标记不完整，质量降为 `PARTIAL` |
| 切片数量不足 | 多余任务 `NO_OUTPUT`，不猜测映射 |
| 上传 5xx/超时 | 指数退避重试（最多 8 次），本地文件保留 |
| 上传 401/403 | `BLOCKED_AUTH`，暂停队列并提示重新授权 |
| 进程崩溃 | 启动时把 `UPLOADING` 重置为 `READY`，继续上传 |
