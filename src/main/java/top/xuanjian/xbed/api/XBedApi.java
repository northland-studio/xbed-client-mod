package top.xuanjian.xbed.api;

import com.google.gson.JsonObject;

import java.io.File;

/**
 * XBed 客户端 API 门面。所有实现都必须满足：
 * HTTPS + Bearer Device Token、不访问管理员接口、上传携带 SHA-256 与幂等键。
 *
 * <p>接口的具体路径由 {@link top.xuanjian.xbed.config.ClientConfig.Api} 提供，
 * 默认全部为空——未配置时不发起任何请求。</p>
 */
public interface XBedApi {

    /** 用 OAuth 授权码换来的 access token 交换 XBed Device Token。 */
    JsonObject deviceAuthorize(String oauthAccessToken, String deviceName) throws ApiException;

    /** 设备状态（用于撤销检测）。 */
    JsonObject deviceStatus() throws ApiException;

    /**
     * 增量拉取赛事生命周期事件。
     *
     * @param cursor 上次返回的 cursor，首轮为 null
     */
    JsonObject fetchEvents(String cursor) throws ApiException;

    /** 证据提交意向：比赛开始时声明本场将上传回放与日志。 */
    void reportIntent(String matchId) throws ApiException;

    /**
     * multipart 上传一份证据。
     *
     * @param kind           replay | log
     * @param idempotencyKey 幂等键，重复上传同一场比赛必须得到同一结果
     */
    JsonObject uploadEvidence(String matchId, String kind, File file, String sha256, String idempotencyKey)
            throws ApiException;
}
