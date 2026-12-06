# 开发规范与工作流

## 1. 硬性约束

| 约束 | 说明 |
| --- | --- |
| 技术基线锁定 | MC 1.12.2 / Forge 14.23.5.2864 / Java 8 / MCP snapshot 20171003 |
| 不迁移 Fabric | 首期只做 Forge 1.12.2 |
| 不 fork/不打包 ReplayMod | 运行期依赖用户自装官方版 |
| 构建只在 CI | 交付产物必须来自 GitHub Actions，禁止以本地 Gradle 产物对外交付 |
| 主线程禁阻塞 | 网络/文件/哈希全部后台线程 |

## 2. 每步一提交（强制）

每完成一个可描述的步骤，执行一次：

```bash
scripts/commit-step.sh "feat(replay): 实现标记插入" "ReplayAdapter 支持 START_CUT/END_CUT 标记插入"
```

脚本会：

1. 按提交类型把条目插入 `CHANGELOG.md` 的 `## [Unreleased]` 对应分组（Added/Fixed/Changed/…）；
2. `git add -A` 并提交；
3. 推到 `origin` 当前分支。

跳过 changelog（仅限纯格式/临时改动）：

```bash
scripts/commit-step.sh "style: 格式化" -
```

### 提交信息格式

```
<type>(<scope>): <摘要>

type: feat | fix | perf | refactor | docs | test | ci | build | chore
scope: auth | api | lifecycle | match | replay | evidence | upload | storage | ui | build
```

一条提交只做一件事；重构与功能不混在一起。

## 3. 分支与发布

- `main`：可构建、CI 绿。
- 功能分支：`feat/<scope>-<short>`，合并前需 CI 通过。
- 发布：`git tag v<semver>` → Actions 构建 → GitHub Release（自动附 JAR + SHA256SUMS）。

## 4. CI

`.github/workflows/build.yml`

| 阶段 | 内容 |
| --- | --- |
| build | JDK 8（temurin）+ `./gradlew build`，含单元测试 |
| checksum | `sha256sum` 生成 `SHA256SUMS.txt` |
| release | tag `v*` 时创建 Release 并上传 JAR 与校验和 |

缓存 `~/.gradle/caches`（ForgeGradle 首次需下载 MC/Forge/MCP，冷启动约 5–10 分钟）。

## 5. 本地开发（云主机）

云开发机只有 JDK 11，且不承担正式构建：

- 允许：写代码、`git` 操作、静态检查、纯 Java 逻辑的快速验证（需 JDK 8 时改用容器）。
- 禁止：用本地编译结果作为"构建通过"的证据；以 Actions 结果为准。

## 6. 测试要求

- 纯逻辑（PKCE、state 校验、状态机跃迁、日志偏移切片、退避策略、SHA-256）用 JUnit 4 覆盖，跑在 CI。
- 涉及 Minecraft/ReplayMod 的行为验证必须真实运行并留档（日志 + `.mcpr`），不接受模拟结论。

## 7. 已知偏差：Forge userdev 基线

**现象**：Forge 官方 maven（`maven.minecraftforge.net` / `files.minecraftforge.net/maven`）只发布了
1.12.2 早期构建的 `-userdev.jar`。实测：

| Forge 版本 | `forge-1.12.2-<ver>-userdev.jar` |
| --- | --- |
| 14.23.5.2847 | 200（可用，5.3 MB） |
| 14.23.5.2854 / 2855 / 2859 / 2860 / 2864 | 404 |

**影响**：`ForgeGradle 2.3` 的 `extractUserdev` 必然失败，构建无法开始。

**当前处理**：

- `gradle.properties` 中 `forge_version=14.23.5.2864` 为**运行期目标**（文档、验收、服务器实际版本）。
- `forge_userdev_version=14.23.5.2847` 为**编译期基线**，仅用于让 `ForgeGradle` 拿到 1.12.2 的
  userdev 与 MCP 映射；两者同属 1.12.2 API，对 Mod 可见的公开接口无差异。
- 该偏差**不影响** `mcmod.info` 的 `mcversion=1.12.2`，产物可直接在 14.23.5.2864 客户端加载（待 P0-A 实测确认）。

**若需严格对齐 2864 编译**，可选方案（需 owner 决策，不擅自切换）：

1. 改用 RetroFuturaGradle 2.x（社区维护，支持 1.12.2 + 2864，但不再属于 ForgeGradle）。
2. 自建 userdev 并托管到内部 maven（成本高，收益仅"版本号一致"）。

无论采用哪种，构建仍只在 GitHub Actions 执行。
