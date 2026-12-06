# XBed API 对接契约（客户端实现侧）

> **状态：临时契约。** 服务端 `docs/API.md` 尚未落地，本文件记录**客户端当前实际发出的请求**，
> 用于契约对齐时逐项核对。地址、字段一旦由服务端确定，只改
> `config/ClientConfig$Api`（路径/超时）与 `api/HttpXBedApi`（字段常量），其它模块不需要改动。
>
> 客户端**不猜测**任何地址：`api.baseUrl`、`oauth.*` 默认为空，未配置时不发起任何网络请求。

## 1. 通用约定

| 项目 | 约定 |
| --- | --- |
| 协议 | HTTPS（生产环境必须；测试环境允许 http://127.0.0.1） |
| 鉴权 | `Authorization: Bearer <Device Token>`（除换取设备令牌的接口） |
| 超时 | 连接 10 s / 读 30 s（可配置） |
| 编码 | JSON UTF-8；上传为 `multipart/form-data` |
| 时钟 | 毫秒时间戳（`at` 缺省时回退服务端下发的 `timestamp`） |

## 2. 玄剑 OAuth（登录一次）

### 2.1 授权请求（浏览器）

```
GET {oauth.authorizeUrl}
  ?response_type=code
  &client_id={oauth.clientId}
  &redirect_uri=http://127.0.0.1:17667/oauth/callback
  &state=<24B base64url>
  &code_challenge=<S256(verifier)>
  &code_challenge_method=S256
  &scope=openid profile device
```

- Public Client：**不带 `client_secret`**。
- 回调只监听 `127.0.0.1`，一次性；校验 `state` 恒定时间比较，失败即拒绝（防 CSRF）。
- 180 秒内未收到回调则本次授权失败。

### 2.2 换取 access token

```
POST {oauth.tokenUrl}
Content-Type: application/x-www-form-urlencoded

grant_type=authorization_code&code=<code>&redirect_uri=<同上>&client_id=<id>&code_verifier=<verifier>
```

响应（标准 OAuth 2.0）：`access_token`、`refresh_token`、`expires_in`（秒）。

### 2.3 刷新

```
POST {oauth.tokenUrl}
grant_type=refresh_token&refresh_token=<rt>&client_id=<id>
```

## 3. 设备授权

```
POST {api.baseUrl}{api.deviceAuthorizePath}     # 默认 /api/client/device/authorize
Content-Type: application/json

{"accessToken":"<OAuth access_token>","client":"xbed-client-mod","deviceName":"XBed Client (Minecraft 1.12.2, Linux, player)"}
```

响应字段（**临时契约**）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `deviceToken` | string | 后续所有请求的 Bearer 令牌 |
| `expiresIn` | number | 有效期（秒） |
| `userId` | string | 玄剑用户 ID（客户端只展示，不用于鉴权） |
| `gameId` | string | **服务端下发**，客户端禁止自行声明 |
| `deviceId` | string | 设备标识（用于用户侧撤销） |

设备令牌过期或收到 401/403：进入 `BLOCKED_AUTH`，暂停上传并提示重新授权；不会静默重试。

## 4. 赛事生命周期事件

```
GET {api.baseUrl}{api.eventsPath}?cursor=<上次 cursor>
Authorization: Bearer <deviceToken>
```

响应：

```json
{
  "events": [
    {"type": "match_start", "matchId": "m-123", "gameId": "g-1", "serverKey": "xbed-lobby-1", "at": 1733550000000},
    {"type": "match_end",   "matchId": "m-123", "at": 1733550600000}
  ],
  "cursor": "c-456"
}
```

支持的事件类型（客户端别名兼容）：

| 语义 | 接受的 `type` 值 |
| --- | --- |
| 比赛开始 | `match_start` / `matchstart` / `start` |
| 比赛结束 | `match_end` / `matchend` / `end` |
| 比赛异常中止 | `match_abort` / `abort` |
| 服务器异常 | `server_down` / `serverdown` |
| 玩家进出 | `player_join` / `player_leave`（当前只记录，不驱动标记） |

轮询策略：进服后每 5 s 一次；失败指数退避 2 s → 60 s；授权失败暂停 15 s；
成功后立即落盘 `cursor`，重启不重复消费。

> 客户端**只认事件**判定比赛起止，不根据聊天、画面或本地时间猜测。

## 5. 证据提交意向

```
POST {api.baseUrl}/api/client/matches/{matchId}/intent
Authorization: Bearer <deviceToken>
Content-Type: application/json

{}
```

比赛开始时调用一次；失败只告警，不影响录制（证据仍会本地生成并上传）。
客户端不声明审核结论、不查询管理员接口。

## 6. 证据上传

```
POST {api.baseUrl}{api.uploadPath}            # 默认 /api/client/evidence
Authorization: Bearer <deviceToken>
Idempotency-Key: <matchId>:replay | <matchId>:log
X-XBed-Sha256: <文件 SHA-256 十六进制>
Content-Type: multipart/form-data; boundary=----xbed<uuid>

matchId=<matchId>
kind=replay | log
sha256=<同上>
file=<二进制>
```

| 项目 | 约定 |
| --- | --- |
| 幂等 | 同一 `Idempotency-Key` 重复上传必须返回同一 `evidenceId` |
| 完整性 | 服务端必须校验 `X-XBed-Sha256` / `sha256` 与文件内容一致 |
| 流式 | 客户端用 chunked 流式发送，不把整文件读进内存 |
| 响应 | 2xx 且 JSON 含 `evidenceId`（临时字段名）视为接收成功 |

错误语义（客户端侧）：

| HTTP | 处理 |
| --- | --- |
| 401 / 403 | `BLOCKED_AUTH`：暂停上传，提示重新授权 |
| 408 / 425 / 429 / 5xx | 可重试：指数退避 1 s → 300 s，最多 8 次 |
| 其它 4xx | `FAILED_FINAL`：不重试，保留本地证据并提示用户 |
| 网络异常 | 可重试（同 5xx 策略） |

**上传失败永不删除本地证据。** 上传成功（`SUBMITTED`）后才允许人工清理。

## 7. 设备状态（撤销检测）

```
GET {api.baseUrl}{api.devicePath}
Authorization: Bearer <deviceToken>
```

返回 401/403 视为设备已撤销。当前实现只在需要刷新令牌时探测，不做高频轮询。

## 8. 契约对齐检查表

- [ ] 接口基址与环境（生产 / 测试）
- [ ] `deviceAuthorize` 字段名、有效期单位、错误码
- [ ] 事件字段命名、`at` 时区与精度、cursor 语义（是否可过期）
- [ ] 事件是否保证顺序、是否可能重复投递（客户端按 `matchId` 幂等处理）
- [ ] 上传大小上限、超时建议、是否要求分片
- [ ] `Idempotency-Key` 规则与冲突响应
- [ ] 401/403 与"设备被撤销"的区分方式
