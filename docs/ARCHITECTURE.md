# 架构说明

## 1. 设计约束

1. **绝不阻塞 Minecraft 主线程**：所有网络、文件 IO、哈希计算、日志切片都在独立后台线程执行；
   主线程只做"投递事件 + 读取内存快照"。
2. **ReplayMod 只有一个出口**：`replay/ReplayAdapter` 是唯一下层入口，其他包不得直接 import
   ReplayMod 类。这样在 ReplayMod 缺失/版本不匹配时，其余功能仍可运行并给出可诊断状态。
3. **证据不可伪造**：无法确认完整起点/终点时，落盘 `captureQuality = PARTIAL`，不上报为完整证据。
4. **任务隔离**：每场比赛一个独立 `MatchTask`，互不覆盖，A 的回放不会挂到 B 上。
5. **崩溃可恢复**：任务状态全部落盘，重启后按状态机续跑；失败任务不静默丢弃。

## 2. 模块划分

| 包 | 职责 | 关键类（规划） |
| --- | --- | --- |
| `auth` | 玄剑 OAuth 2.0（Authorization Code + PKCE S256 + Loopback 回调 + state 校验），设备授权换取 Device Token，启动时静默续期 | `OAuthConfig` `Pkce` `LoopbackCallbackServer` `AuthManager` `TokenStore` |
| `api` | XBed REST 客户端，HTTPS + Bearer Device Token，统一超时/退避/错误码映射 | `XBedApi` `ApiException` `dto/*` |
| `lifecycle` | 拉取赛事生命周期事件（`GET /api/client/matches/events?cursor=`），持久化 cursor | `EventPoller` `CursorStore` |
| `match` | 比赛状态机、比赛上下文、任务创建 | `MatchStateMachine` `MatchContext` `MatchRegistry` |
| `replay` | ReplayMod 适配层：版本检测、录制状态、插入标记、等待后处理、产出独立 `.mcpr`、完整性校验 | `ReplayAdapter`（接口） `ReplayModAdapter` `NoReplayAdapter` |
| `evidence` | 日志目录探测、偏移量记录、按偏移切片、完整性判定 | `LogCollector` `LogSlice` |
| `upload` | 上传队列、指数退避重试、幂等键、SHA-256、崩溃恢复 | `UploadQueue` `Uploader` `RetryPolicy` |
| `storage` | 本地任务持久化（JSON + 原子写），目录布局与清理策略 | `TaskStore` `AtomicJsonFile` |
| `ui` | 配置界面（账号/授权/兼容性/队列/最近结果）+ HUD 状态 | `GuiXBedConfig` `HudRenderer` |

## 3. 比赛状态机

```
IDLE
 └─(进服)→ IN_SERVER
      └─(match_start 事件)→ RECORDING ──┬─(match_end)→ CUTTING → UPLOAD_QUEUED → UPLOADING → SUBMITTED
                                        │                    └─(切片失败)→ FAILED_RETRYABLE
                                        ├─(玩家掉线)→ INTERRUPTED（标记 PARTIAL，等待重连判定）
                                        └─(下一个 match_start)→ 关闭上一场切片，开新切片
```

要点：

- 状态跃迁只由 **XBed 生命周期事件**驱动，禁止用聊天内容、画面、本地时间猜测。
- 断线重连后若无法确认录制连续性 → `captureQuality = PARTIAL`。
- 错过 `match_start`（客户端后启动）→ 该场只能标记 `PARTIAL` 或直接放弃录制，并向服务端上报原因。

## 4. 线程模型

| 线程 | 职责 |
| --- | --- |
| Minecraft 客户端主线程 | Mod 生命周期、UI、向后台投递事件 |
| `xbed-io`（单线程） | 任务落盘、日志切片、哈希 |
| `xbed-net`（单线程/固定池） | OAuth、事件轮询、上传 |
| `xbed-replay-watch` | 轮询 ReplayMod 后处理完成状态 |

所有跨线程数据用不可变快照 + `ConcurrentHashMap`，避免在渲染/主线程加锁。

## 5. 本地数据布局

```
<gameDir>/xbed/
├── config.json           # 用户配置（不含任何令牌明文以外的敏感项）
├── tokens.json           # Device Token / Refresh Token（权限 600，仅本机）
├── tasks/<matchId>.json  # 比赛任务与状态
├── evidence/<matchId>.log
├── replays/<matchId>.mcpr
└── logs/xbed-<date>.log  # Mod 自身诊断日志
```
