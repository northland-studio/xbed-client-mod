package top.xuanjian.xbed.lifecycle;

import com.google.gson.JsonObject;
import top.xuanjian.xbed.util.Json;

/**
 * XBed 赛事生命周期事件。
 *
 * <p>比赛状态**只能**由这些事件驱动：禁止根据聊天消息、画面或本地时间猜测。
 * 字段名为临时契约，以服务端 docs/API.md 为准。</p>
 */
public class MatchEvent {

    public enum Type {
        MATCH_START,
        MATCH_END,
        PLAYER_JOIN,
        PLAYER_LEAVE,
        MATCH_ABORT,
        SERVER_DOWN,
        UNKNOWN
    }

    public final Type type;
    public final String matchId;
    public final String gameId;
    public final String serverKey;
    public final long at;
    public final String rawType;

    public MatchEvent(Type type, String matchId, String gameId, String serverKey, long at, String rawType) {
        this.type = type;
        this.matchId = matchId;
        this.gameId = gameId;
        this.serverKey = serverKey;
        this.at = at;
        this.rawType = rawType;
    }

    public static MatchEvent parse(JsonObject obj) {
        String rawType = Json.str(obj, "type", "unknown");
        String matchId = Json.str(obj, "matchId", null);
        String gameId = Json.str(obj, "gameId", null);
        String serverKey = Json.str(obj, "serverKey", null);
        long at = Json.lng(obj, "at", Json.lng(obj, "timestamp", System.currentTimeMillis()));
        return new MatchEvent(mapType(rawType), matchId, gameId, serverKey, at, rawType);
    }

    private static Type mapType(String raw) {
        if (raw == null) {
            return Type.UNKNOWN;
        }
        switch (raw.toLowerCase()) {
            case "match_start":
            case "matchstart":
            case "start":
                return Type.MATCH_START;
            case "match_end":
            case "matchend":
            case "end":
                return Type.MATCH_END;
            case "player_join":
                return Type.PLAYER_JOIN;
            case "player_leave":
                return Type.PLAYER_LEAVE;
            case "match_abort":
            case "abort":
                return Type.MATCH_ABORT;
            case "server_down":
            case "serverdown":
                return Type.SERVER_DOWN;
            default:
                return Type.UNKNOWN;
        }
    }

    @Override
    public String toString() {
        return "MatchEvent{" + type + ", match=" + matchId + "}";
    }
}
