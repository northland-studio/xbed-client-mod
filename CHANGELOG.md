# Changelog

本项目所有值得注意的变更都记录在此文件。

格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，
版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。
每次功能/修复提交都应同步更新本文件（由 `scripts/commit-step.sh` 自动插入条目）。

## [Unreleased]

### Added

- 完成 auth( PKCE+loopback+设备令牌)、api、lifecycle、match 状态机、replay 适配与产物校验、evidence 日志切片、upload 队列、UI、运行时装配与测试模式
- 初始化仓库与 Forge 1.12.2 工程骨架（Gradle 4.10.3 + ForgeGradle 2.3 + Java 8，版本常量锁定在 `gradle.properties`）
- 新增 `top.xuanjian.xbed.XBedClient` 客户端 Mod 入口与 `mcmod.info` 元数据
- 新增 GitHub Actions 构建流水线：JDK 8 编译、单元测试、产物 SHA-256、tag 触发 GitHub Release
- 新增每步提交脚本 `scripts/commit-step.sh`（自动写入 CHANGELOG 并推送远端）
- 新增文档：架构说明、ReplayMod 兼容性报告（占位）、API 对接契约（占位）、开发规范、安全声明

### Changed

- 客户端契约改为 XBed 服务端实现（xbed-website `docs/CLIENT-PROTOCOL.md` / `apps/api/src/routes/client.ts`）：
  授权走 `/api/client/auth/{start,poll,refresh,logout}`（PKCE S256，公共客户端，移除本机 loopback 回调与全部 OAuth 配置），
  事件走 `GET /api/client/matches/events`（`eventType`/`occurredAt`/`matchStatus`/`participantGameIds`，`hasMore` 连续翻页，cursor=0 快照按 matchId 去重），
  意向走 `/api/client/matches/{id}/evidence-intent`（比赛结束后登记，kind 为 `replay`/`latest_log`），
  上传走 `/api/client/matches/{id}/evidence/{replay|log}`（multipart 仅 `file`，必须收到含 `ok`/`evidence` 的 JSON 才算成功）

### Notes

- ReplayMod 不参与编译期依赖，也不被打包；后续由 Adapter 通过受控反射/官方 API 接入
- 正式构建只在 CI 执行，本地环境不承担交付构建

### Build

- Forge 官方 maven 未发布 14.23.5.2854+ 的 1.12.2 userdev 包，编译期改用 2847 基线（同 1.12.2 API），运行期目标仍为 2864；偏差与备选方案记入 docs/DEVELOPMENT.md

### Fixed

- 修正 ReplayMod 标记同毫秒顺序未定义的问题；同步修正退避测试期望值
- .gitignore 的运行目录规则改为锚定仓库根，此前 src/main/java/top/xuanjian/xbed 被 xbed/ 规则吞掉导致 jar 为空；CI 新增主类存在性断言

### Docs

- 核验 1.12.2 录制生命周期、三种标记语义、分段状态机与后处理时序；给出三场连续比赛的标记轨迹、反射清单与 P0-B 实测清单（源码 6ad5bdf / jar 2.6.24 sha256 98ad0d9d）

### CI

- 无头验收改为三步把 ReplayMod 生产 jar 变成 dev 可用：① SpecialSource 按 `genSrgs.srgToMcp` 整体 SRG→MCP 重映射；
  ② ASM 再把残留的 SRG 名（mixin 里 `@Shadow func_xxx` 这类字面量声明、ReplayMod 覆写 MC 方法的成员、
  引用、注解字符串、字符串常量）改成 MCP 名——Mixin 0.8.2 的 `@Shadow` 只做目标类直接匹配 + env remapper，不查 refmap；
  ③ refmap 的 key/value 统一成 MCP 名。ForgeGradle 2.3 并无 `createSrgToMcp` 任务，此前只打警告导致参数被静默跳过、
  客户端在 Mixin apply 阶段直接退出
- ReplayMod 源 jar 从 `libs/` 移到 `ci-libs/`：ForgeGradle 会把 `libs` 整个目录加进 compile 配置，
  未重映射的 SRG jar 会与重映射后的 jar 同时出现在客户端 classpath 上（实测扫到 3 个 coremod）
- ReplayMod 以生产 SRG 名编译，dev 环境目标类为 MCP 名，需 -Dmixin.env.remapRefMap + createSrgToMcp 生成的 output.srg
- 修复 FML 重复扫描 run/mods 导致 DuplicateModsFound，以及 ASM 5.2 无法解析 META-INF/versions/9 类条目导致 jar 被忽略
- 修复 LWJGL2 在 Xvfb 下枚举显示模式为空导致的 ArrayIndexOutOfBoundsException；补充 GL 库与 xrandr 诊断
- 新增 p0-headless workflow（xvfb + llvmpipe + 本地 1.12.2 服务端 + 官方 ReplayMod）、TestMode 注入三场比赛、assert_p0b.py 断言三份独立 .mcpr
