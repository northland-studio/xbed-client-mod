# 安装与使用说明

面向参赛选手。整个过程只需要做一次，之后正常进服打比赛即可。

## 1. 环境要求

| 项目 | 要求 |
| --- | --- |
| Minecraft | **1.12.2** |
| Forge | **14.23.5.2864**（`14.23.5.2854` 及以上同系列亦可，安装器版本需一致） |
| Java | **Java 8**（64 位） |
| ReplayMod | **官方版 1.12.2-2.6.24**，必须自行安装，本 Mod 不打包它 |
| 内存 | 建议 4 GB 以上（ReplayMod 录制较吃内存） |

> 不要使用 Fabric 版 ReplayMod，也不要安装任何"ReplayMod 修改版/精简版"。

## 2. 安装步骤

1. **装好 Forge 1.12.2**：用官方安装器安装 `1.12.2-forge-14.23.5.2864`，启动器里出现对应版本。
2. **装 ReplayMod**：把 `replaymod-1.12.2-2.6.24.jar` 放进 `.minecraft/mods/`。
3. **装本 Mod**：从 [Releases](https://github.com/northland-studio/xbed-client-mod/releases) 下载
   `xbed-client-<version>+mc1.12.2.jar`，同样放进 `.minecraft/mods/`。
4. **核对文件完整性**（可选但建议）：

   ```bash
   sha256sum xbed-client-*.jar   # 与 Release 里的 SHA256SUMS.txt 对照
   ```

5. 启动游戏，进入 **Mods 列表 → XBed Client Mod → Config**，或游戏内按 **K** 打开设置界面。

## 3. 首次授权

1. 打开设置界面，点「登录玄剑账号」。
2. 浏览器会自动打开玄剑授权页；**在浏览器里完成登录与授权**（客户端不会索要你的密码）。
3. 授权完成后浏览器提示可以关闭页面，游戏内 HUD 状态变为 `AUTHORIZED`。
4. 设备令牌保存在 `.minecraft/xbed/auth/token.json`，之后启动自动续期。
5. 如需换号或撤销：设置界面点「退出玄剑账号」，或在玄剑账号安全页撤销该设备。

> 授权走 OAuth 2.0 Authorization Code + PKCE，回调只监听本机 `127.0.0.1:17667`。
> 如果这个端口被占用，可在 `xbed/config.json` 里改 `oauth.redirectPort`（需与玄剑后台登记的一致）。

## 4. 打比赛

1. 正常启动游戏、进入 XBed 赛事服务器。
2. HUD 会显示：授权状态 / 录制状态 / 上传状态。
3. 服务端下发「比赛开始」后自动进入录制，比赛结束自动收尾；**不需要任何手动操作**。
4. 比赛期间**不要手动停止 ReplayMod 录制**，否则本场只能拿到部分证据。
5. 打完可以正常退出服务器或退出游戏；切片在断开连接后由 ReplayMod 完成，
   上传失败会自动重试，关掉游戏下次启动会继续。

## 5. 本地文件在哪里

| 路径（相对 `.minecraft`） | 内容 | 能否删除 |
| --- | --- | --- |
| `xbed/config.json` | 客户端配置（含服务地址） | 删了会重置为默认 |
| `xbed/auth/token.json` | 设备令牌 | 删了需要重新授权 |
| `xbed/tasks/*.json` | 每场比赛的任务与上传状态 | 上传成功后可清理 |
| `xbed/evidence/*.log` | 本场比赛窗口内的日志切片 | 上传成功后可清理 |
| `replay_recordings/recording/*.mcpr` | 比赛切片回放 | 上传成功后可清理 |
| `replay_recordings/raw/*.mcpr` | ReplayMod 的整场原始录制（含大厅） | **不会上传**，可自行删除 |

> 上传成功（`SUBMITTED`）之前请不要删本地文件，否则这场就没有证据了。

## 6. 常见问题

**Q：HUD 显示「ReplayMod 不可用」，不录制。**
A：确认 `mods/` 里是官方 `replaymod-1.12.2-2.6.24.jar`，且 Forge 版本是 1.12.2 系列。装好后重启游戏。

**Q：日志采集要不要开？**
A：默认关闭。开启前会明确告知采集范围与风险（日志可能含聊天内容和服务器地址）。
只有赛事要求提交日志时才需要开启，且可随时关闭。

**Q：上传一直失败？**
A：HUD 会显示失败原因。网络类失败会自动指数退避重试（最长 5 分钟一次，最多 8 次）；
`BLOCKED_AUTH` 表示授权失效，需要重新登录。本地证据不会因为失败被删除。

**Q：换电脑/重装系统怎么办？**
A：重新授权一次即可；旧设备可在玄剑账号安全页撤销。

**Q：能不能用别的 ReplayMod 版本？**
A：不能保证。适配层是按 2.6.24 的 `ReplayModRecording` / `PacketListener` / `MarkerProcessor`
接口做的运行期探测，版本不符会直接判定「不可用」而不是静默出错。
