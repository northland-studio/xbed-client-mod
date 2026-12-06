# XBed Client Mod

[XBed 玄剑起床战争赛事平台](https://github.com/northland-studio/xbed) 的官方赛事辅助客户端。
安装后一次浏览器授权，之后正常进服比赛，即可自动完成**比赛录制、日志采集、证据上传**。

> **项目状态：P0 技术验证阶段（未通过验收，禁止对外宣称可用）。**
> 当前仓库处于工程骨架阶段，功能尚未实现，详见 [ROADMAP](#roadmap)。

---

## 一、技术基线（锁定，不得迁移）

| 项目 | 版本 |
| --- | --- |
| Minecraft | 1.12.2 |
| Forge | 14.23.5.2864 |
| Java | 8 |
| ReplayMod | 官方版 1.12.2-2.6.24（**不打包，不 fork**） |
| Mappings | MCP snapshot 20171003-1.12 |
| 构建 | ForgeGradle 2.3-SNAPSHOT + Gradle 4.10.3 |

明确不做：迁移 Fabric、修改/分叉 ReplayMod、把 ReplayMod 打进 Mod JAR。

## 二、核心思路

ReplayMod 无法可靠地在服务器会话中途创建"全新录制"，因此本 Mod 采用：

```
底层完整会话录制（ReplayMod 原生）
        ↓
比赛生命周期事件 → 插入 ReplayMod 原生标记（START_CUT / END_CUT）
        ↓
断开连接后 ReplayMod 原生后处理切片
        ↓
得到每场比赛独立的 .mcpr → 校验 → 上传
```

不自行重写 `.mcpr` 容器，不使用完整会话文件冒充比赛回放。
技术细节见 [docs/REPLAYMOD-COMPAT.md](docs/REPLAYMOD-COMPAT.md)。

## 三、构建

正式构建**只在 GitHub Actions 上执行**，不依赖任何开发者本地 Gradle 环境：

```bash
git tag v0.1.0 && git push origin v0.1.0   # 触发构建 + Release
```

产物：`xbed-client-<version>+mc1.12.2.jar` 与对应 `SHA256SUMS.txt`。

本地如需临时编译，需自备 **JDK 8**；云开发机仅跑源码与静态检查（见 docs/DEVELOPMENT.md）。

## 四、目录结构

```
src/main/java/top/xuanjian/xbed/
├── XBedClient.java      # Mod 入口（@Mod）
├── auth/                # 玄剑 OAuth 2.0 + PKCE + 设备授权
├── api/                 # XBed API 客户端（Bearer Device Token）
├── lifecycle/           # 赛事生命周期事件拉取（cursor）
├── match/               # 比赛状态机与任务模型
├── replay/              # ReplayMod Adapter（唯一接触 ReplayMod 的地方）
├── evidence/            # 日志采集（偏移量切片）
├── upload/              # 上传队列、重试、幂等
├── storage/             # 本地任务持久化
└── ui/                  # 配置界面 + HUD
```

## 五、文档

| 文档 | 内容 |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 模块划分、线程模型、状态机 |
| [docs/REPLAYMOD-COMPAT.md](docs/REPLAYMOD-COMPAT.md) | ReplayMod 兼容性与切片验证矩阵 |
| [docs/API.md](docs/API.md) | XBed API 对接契约（以服务端为准） |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | 提交规范、每步提交 + CHANGELOG 工作流、CI |
| [SECURITY.md](SECURITY.md) | 安全与隐私声明（令牌、日志、回放） |
| [CHANGELOG.md](CHANGELOG.md) | 变更记录 |

## 六、Roadmap

- [x] 工程骨架 / 构建流水线
- [x] P0-A ReplayMod 标记与切片机制预研（源码级核验，见 docs/REPLAYMOD-COMPAT.md）
- [ ] P0-B 三场连续比赛切片验证（真实运行，三个独立 `.mcpr`）
- [ ] P0-C 1.12.2 客户端 ↔ 现有服务端协议兼容验证
- [ ] P0-D 上传/重试/恢复/幂等验证（Mock + 真实 API）
- [ ] OAuth 登录与设备授权
- [ ] 赛事生命周期识别与比赛任务隔离
- [ ] 日志采集与授权提示
- [ ] 上传队列与崩溃恢复
- [ ] 配置界面与 HUD

## 七、License

内部项目，授权方式待定（未声明开源许可前，默认保留所有权利）。

---

Northland Studio · 玄剑公会
