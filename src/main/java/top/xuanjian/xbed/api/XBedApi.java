package top.xuanjian.xbed.api;

import com.google.gson.JsonObject;

import java.io.File;
import java.util.Map;

/**
 * XBed 客户端 API 门面，契约以 xbed-website {@code docs/CLIENT-PROTOCOL.md}
 * 与 {@code apps/api/src/routes/client.ts} 为准。
 *
 * <p>鉴权：除授权 start/poll/refresh 外，全部携带 {@code Authorization: Bearer <accessToken>}。
 * 路径常量集中在 {@link HttpXBedApi}。</p>
 */
public interface XBedApi {

    /** 发起设备授权：提交 PKCE challenge，换回 state 与浏览器授权地址。 */
    JsonObject authStart(String codeChallenge, String deviceHint) throws ApiException;

    /**
     * 轮询授权结果。
     *
     * @param device 设备信息（服务端 zod strict，多余字段会 400）
     * @return {@code {"status":"pending"}} 或带令牌的 {@code {"status":"authorized", ...}}
     */
    JsonObject authPoll(String state, String codeVerifier, JsonObject device) throws ApiException;

    /** 轮换令牌：旧 refresh 立即作废，重放会触发整族撤销（401）。 */
    JsonObject authRefresh(String refreshToken, JsonObject device) throws ApiException;

    /** 撤销本设备（尽力而为，本地令牌由调用方先行清空）。 */
    void authLogout(String accessToken) throws ApiException;

    /**
     * 增量拉取赛事生命周期事件。
     *
     * @param cursor 上次的 seq 游标，首轮传 null
     * @param limit  单页条数（服务端上限 200）
     */
    JsonObject fetchEvents(String cursor, int limit) throws ApiException;

    /**
     * 登记证据提交意向（比赛结束后才有宽限意义）。
     *
     * @param kind replay | latest_log
     */
    void reportIntent(String matchId, String kind) throws ApiException;

    /**
     * multipart 上传一份证据。
     *
     * @param kind         路径段：replay | log
     * @param extraHeaders 录制区间 / 日志完整性 / 录制异常等审计头
     */
    JsonObject uploadEvidence(String matchId, String kind, File file, Map<String, String> extraHeaders)
            throws ApiException;
}
