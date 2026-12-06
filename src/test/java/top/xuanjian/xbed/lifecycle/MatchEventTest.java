package top.xuanjian.xbed.lifecycle;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MatchEventTest {

    private static JsonObject json(String text) {
        return new JsonParser().parse(text).getAsJsonObject();
    }

    @Test
    public void parsesCanonicalNames() {
        assertEquals(MatchEvent.Type.MATCH_START,
                MatchEvent.parse(json("{\"type\":\"match_start\",\"matchId\":\"m1\"}")).type);
        assertEquals(MatchEvent.Type.MATCH_END,
                MatchEvent.parse(json("{\"type\":\"match_end\",\"matchId\":\"m1\"}")).type);
        assertEquals(MatchEvent.Type.MATCH_ABORT,
                MatchEvent.parse(json("{\"type\":\"match_abort\"}")).type);
        assertEquals(MatchEvent.Type.SERVER_DOWN,
                MatchEvent.parse(json("{\"type\":\"server_down\"}")).type);
    }

    @Test
    public void parsesAliasesAndIsCaseInsensitive() {
        assertEquals(MatchEvent.Type.MATCH_START, MatchEvent.parse(json("{\"type\":\"START\"}")).type);
        assertEquals(MatchEvent.Type.MATCH_END, MatchEvent.parse(json("{\"type\":\"MatchEnd\"}")).type);
        assertEquals(MatchEvent.Type.UNKNOWN, MatchEvent.parse(json("{\"type\":\"whatever\"}")).type);
        assertEquals(MatchEvent.Type.UNKNOWN, MatchEvent.parse(json("{}")).type);
    }

    @Test
    public void carriesFieldsAndTimestampFallback() {
        MatchEvent e = MatchEvent.parse(json(
                "{\"type\":\"match_start\",\"matchId\":\"m9\",\"gameId\":\"g1\",\"serverKey\":\"s1\",\"at\":123}"));
        assertEquals("m9", e.matchId);
        assertEquals("g1", e.gameId);
        assertEquals("s1", e.serverKey);
        assertEquals(123L, e.at);

        long before = System.currentTimeMillis();
        MatchEvent noTime = MatchEvent.parse(json("{\"type\":\"match_start\"}"));
        assertEquals(true, noTime.at >= before);
    }

    @Test
    public void unknownTypeKeepsRawValue() {
        MatchEvent e = MatchEvent.parse(json("{\"type\":\"something_new\"}"));
        assertEquals(MatchEvent.Type.UNKNOWN, e.type);
        assertEquals("something_new", e.rawType);
    }
}
