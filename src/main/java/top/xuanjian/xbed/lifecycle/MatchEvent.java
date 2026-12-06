package top.xuanjian.xbed.lifecycle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import top.xuanjian.xbed.util.Json;
import top.xuanjian.xbed.util.Logs;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * XBed 赛事生命周期事件（服务端 {@code GET /api/client/matches/events}）。
 *
 * <p>比赛状态**只能**由这些事件驱动：禁止根据聊天消息、画面或本地时间猜测。
 * 字段以 xbed-website {@code apps/api/src/lib/lifecycle.ts} 的 ClientLifecycleEvent 为准。</p>
 */
public class MatchEvent {

    public enum Type {
        MATCH_START,
        MATCH_END,
        PLAYER_JOIN,
        PLAYER_LEAVE,
        MATCH_ABORT,
        UNKNOWN
    }

    public final Type type;
    /** 服务端内部比赛 ID（数字），证据上传与意向登记都用它。 */
    public final String matchId;
    public final String gameId;
    public final String serverKey;
    /** occurredAt（ISO8601）转成的毫秒时间戳。 */
    public final long at;
    public final String rawType;
    /** live / pending / approved / …：只有 live 才允许开录。 */
    public final String matchStatus;
    public final long seq;
    public final String eventId;

    public MatchEvent(Type type, String matchId, String gameId, String serverKey, long at, String rawType,
                      String matchStatus, long seq, String eventId) {
        this.type = type;
        this.matchId = matchId;
        this.gameId = gameId;
        this.serverKey = serverKey;
        this.at = at;
        this.rawType = rawType;
        this.matchStatus = matchStatus;
        this.seq = seq;
        this.eventId = eventId;
    }

    /** 首次连接（cursor=0）时服务端补发的进行中比赛快照伪事件。 */
    public boolean isSnapshot() {
        return seq == 0 && eventId != null && eventId.startsWith("snapshot-");
    }

    public boolean isLive() {
        return "live".equalsIgnoreCase(matchStatus);
    }

    /**
     * @param localUsername 本地 Minecraft 用户名，用于从 participantGameIds 里挑出自己的 gameId
     */
    public static MatchEvent parse(JsonObject obj, String localUsername) {
        String rawType = Json.str(obj, "eventType", null);
        if (rawType == null) {
            rawType = Json.str(obj, "type", "unknown");
        }
        String matchId = Json.str(obj, "matchId", null);
        if (matchId == null) {
            matchId = Json.str(obj, "matchExternalId", null);
        }
        String serverKey = Json.str(obj, "serverKey", null);
        long at = toEpochMillis(Json.str(obj, "occurredAt", null));
        String matchStatus = Json.str(obj, "matchStatus", "");
        long seq = Json.lng(obj, "seq", 0L);
        String eventId = Json.str(obj, "eventId", null);
        return new MatchEvent(mapType(rawType), matchId, pickGameId(obj, localUsername), serverKey,
                at, rawType, matchStatus, seq, eventId);
    }

    /** 服务端不直接给 gameId：取 participantGameIds 里与本地用户名相同的一项，单人时取唯一项。 */
    private static String pickGameId(JsonObject obj, String localUsername) {
        JsonElement e = obj.get("participantGameIds");
        if (e == null || !e.isJsonArray()) {
            return null;
        }
        JsonArray ids = e.getAsJsonArray();
        String single = null;
        for (JsonElement item : ids) {
            if (item == null || item.isJsonNull()) {
                continue;
            }
            String id = item.getAsString();
            if (single == null) {
                single = id;
            }
            if (localUsername != null && id.equalsIgnoreCase(localUsername)) {
                return id;
            }
        }
        return ids.size() == 1 ? single : null;
    }

    private static long toEpochMillis(String iso) {
        if (iso == null || iso.isEmpty()) {
            return System.currentTimeMillis();
        }
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (DateTimeParseException ex) {
            Logs.warn("无法解析事件时间: {}", iso);
            return System.currentTimeMillis();
        }
    }

    private static Type mapType(String raw) {
        if (raw == null) {
            return Type.UNKNOWN;
        }
        switch (raw.toLowerCase()) {
            case "match.started":
                return Type.MATCH_START;
            case "match.finished":
                return Type.MATCH_END;
            case "match.abnormal":
                return Type.MATCH_ABORT;
            case "participant.joined":
                return Type.PLAYER_JOIN;
            case "participant.left":
                return Type.PLAYER_LEAVE;
            default:
                return Type.UNKNOWN;
        }
    }

    @Override
    public String toString() {
        return "MatchEvent{" + type + ", match=" + matchId + ", status=" + matchStatus + ", seq=" + seq + "}";
    }
}
