# XBed Client Mod

[XBed 玄剑起床战争赛事平台](https://github.com/northland-studio/xbed) 的官方赛事辅助客户端（Minecraft 1.12.2 / Forge）。

装好之后**只授权一次**，之后正常进服打比赛，客户端自动完成：

```
玄剑 OAuth 授权 → XBed 设备授权 → 自动识别比赛 → 底层整段录制
   → 比赛标记 → 断线后切片 → 每场独立 .mcpr + 独立日志 → 自动上传
```

> **项目状态：v0.2 功能开发完成（P0-B 三场切片验证见 docs/TESTING.md）。**
> XBed 服务端接口契约为临时版本，联调前需按 [docs/API.md](docs/API.md) 对齐。

---

## 一、技术基线（锁定，不得迁移）

| 项目 | 版本 |
| --- | --- |
| Minecraft | 1.12.2 |
| Forge | 14.23.5.2864（编译期 userdev 基线 14.23.5.2847，见 docs/DEVELOPMENT.md §7） |
| Java | 8 |
| ReplayMod | 官方版 1.12.2-2.6.24（**不打包、不 fork、不发版**） |
| Mappings | MCP snapshot_20171003 |
| 构建 | ForgeGradle 2.3-SNAPSHOT + Gradle 4.10.3 |

明确不做：迁移 Fabric、修改/分叉 ReplayMod、把 ReplayMod 打进 Mod JAR、保存用户密码、在 JAR 内放 `client_secret`。

## 二、核心思路

ReplayMod 无法在会话中途可靠地"重新开始一段录制"，所以采取**整段录制 + 原生标记 + 断线切片**：

```
底层完整会话录制（ReplayMod 原生，含大厅）
        ↓  进服 START_CUT@0：大厅永不出证据
比赛事件 → 插入 ReplayMod 原生标记（END_CUT / START_CUT / SPLIT）
        ↓
断线后由 ReplayMod 自身完成后处理
        ↓
每场一份独立 .mcpr → 校验 duration/结构 → 绑定任务 → 上传
```

不重写 `.mcpr` 容器、不用整场文件冒充比赛回放。机制核验见 [docs/REPLAYMOD-COMPAT.md](docs/REPLAYMOD-COMPAT.md)。

## 三、功能

- **授权**：OAuth 2.0 Authorization Code + PKCE(S256)，本机 `127.0.0.1:17667` 回调，state 校验；
  换取 XBed Device Token 后自动续期；401/403 → 暂停上传并提示重新授权。
- **比赛识别**：只认服务端事件（`match_start` / `match_end` / `match_abort` / `server_down`），
  cursor 落盘、失败退避，禁止用聊天或画面猜测。
- **录制与切片**：整段录制 + 三个原生标记；断线后按 `_0/_1/_2` 顺序把切片绑定到对应比赛，
  数量不足时标 `NO_OUTPUT` 而不是乱挂。
- **日志采集**：按字节偏移只切"比赛窗口内新增"的日志；**首次必须显式授权**，可随时关闭。
- **上传**：幂等键 `matchId:kind`、SHA-256 校验头、指数退避（1 s→300 s，最多 8 次）、
  崩溃恢复；上传失败**绝不删除**本地证据。
- **界面**：常驻 HUD（授权/录制/上传状态），按 **K** 打开设置；Forge Mods 列表的 Config 入口。

## 四、安装与使用

见 [docs/INSTALL.md](docs/INSTALL.md)。

## 五、构建

正式构建**只在 GitHub Actions 上执行**（云开发机只有 JDK 11，跑不了 ForgeGradle 2.3）：

```bash
git tag v0.2.0 && git push origin v0.2.0    # 构建 + 上传 Release 资产
```

- `build.yml`：JDK 8 编译 + 38 个单元测试 + 产物断言（jar 内必须有 `mcmod.info` 与主类）+ `SHA256SUMS.txt`。
- `p0-headless.yml`：无头客户端真机录制验收（xvfb + llvmpipe + 本地 1.12.2 服务端 + 官方 ReplayMod）。

产物：`xbed-client-<version>+mc1.12.2.jar` + `SHA256SUMS.txt`。

## 六、目录结构

```
src/main/java/top/xuanjian/xbed/
├── XBedClient.java      # @Mod 入口，Forge 事件接线
├── XBedRuntime.java     # 装配根（唯一持有全局可变状态）
├── TestMode.java        # 无人值守验证模式（仅 -Dxbed.testmode=1）
├── auth/                # PKCE / loopback 回调 / 令牌存储 / 授权状态机
├── api/                 # XBed REST 客户端（临时契约集中在此）
├── lifecycle/           # 事件轮询、cursor、事件模型
├── match/               # 比赛状态机、任务模型
├── replay/              # ReplayMod 适配（唯一出口）、标记常量、产物校验
├── evidence/            # 日志偏移切片
├── upload/              # 上传队列、退避策略
├── storage/             # 任务持久化（原子写、损坏隔离）
├── ui/                  # HUD、设置界面、GuiFactory
└── util/                # Io / Json / Http / Logs（无 MC 依赖，可单测）
```

## 七、文档

| 文档 | 内容 |
| --- | --- |
| [docs/INSTALL.md](docs/INSTALL.md) | 选手安装、首次授权、常见问题 |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 模块、状态机、标记轨迹、线程模型、数据布局 |
| [docs/REPLAYMOD-COMPAT.md](docs/REPLAYMOD-COMPAT.md) | ReplayMod 兼容性报告（源码 + 字节码级核验） |
| [docs/API.md](docs/API.md) | XBed API 对接契约（客户端实现侧，待服务端对齐） |
| [docs/TESTING.md](docs/TESTING.md) | 单元测试与真实录制/切片验证报告 |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | 构建、提交规范、CI、userdev 基线偏差 |
| [SECURITY.md](SECURITY.md) | 安全与隐私声明 |
| [CHANGELOG.md](CHANGELOG.md) | 变更记录 |

## 八、Roadmap

- [x] 工程骨架 / 构建流水线 / Release
- [x] P0-A ReplayMod 标记与切片机制预研
- [x] 授权链路（OAuth + PKCE + 设备令牌 + 续期）
- [x] 赛事事件识别与比赛任务隔离
- [x] 录制标记、切片绑定、完整性校验
- [x] 日志采集（偏移切片 + 显式授权）
- [x] 上传队列（幂等 / 退避 / 崩溃恢复）
- [x] 配置界面与 HUD
- [x] 单元测试 + CI
- [ ] P0-B 三场连续比赛真机切片验证（无头流水线已就绪，结果见 docs/TESTING.md）
- [ ] P0-C 1.12.2 客户端 ↔ 现有服务端协议兼容验证（需真实服务端）
- [ ] P0-D 真实 API 联调（契约对齐后）

## 九、License

内部项目，授权方式待定（未声明开源许可前，默认保留所有权利）。

---

Northland Studio · 玄剑公会
