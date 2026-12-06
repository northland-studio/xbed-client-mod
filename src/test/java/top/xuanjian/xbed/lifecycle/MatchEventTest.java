package top.xuanjian.xbed.lifecycle;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MatchEventTest {

    private static JsonObject json(String text) {
        return new JsonParser().parse(text).getAsJsonObject();
    }

    @Test
    public void mapsServerEventTypes() {
        assertEquals(MatchEvent.Type.MATCH_START,
                MatchEvent.parse(json("{\"eventType\":\"match.started\"}"), "me").type);
        assertEquals(MatchEvent.Type.MATCH_END,
                MatchEvent.parse(json("{\"eventType\":\"match.finished\"}"), "me").type);
        assertEquals(MatchEvent.Type.MATCH_ABORT,
                MatchEvent.parse(json("{\"eventType\":\"match.abnormal\"}"), "me").type);
        assertEquals(MatchEvent.Type.PLAYER_JOIN,
                MatchEvent.parse(json("{\"eventType\":\"participant.joined\"}"), "me").type);
        assertEquals(MatchEvent.Type.PLAYER_LEAVE,
                MatchEvent.parse(json("{\"eventType\":\"participant.left\"}"), "me").type);
        assertEquals(MatchEvent.Type.UNKNOWN,
                MatchEvent.parse(json("{\"eventType\":\"server_down\"}"), "me").type);
    }

    @Test
    public void fallsBackToLegacyTypeFieldAndIsCaseInsensitive() {
        assertEquals(MatchEvent.Type.MATCH_START, MatchEvent.parse(json("{\"type\":\"match.started\"}"), null).type);
        assertEquals(MatchEvent.Type.MATCH_END, MatchEvent.parse(json("{\"eventType\":\"MATCH.FINISHED\"}"), null).type);
        assertEquals(MatchEvent.Type.UNKNOWN, MatchEvent.parse(json("{\"eventType\":\"whatever\"}"), null).type);
        assertEquals(MatchEvent.Type.UNKNOWN, MatchEvent.parse(json("{}"), null).type);
    }

    @Test
    public void readsOccurredAtAsIso8601() {
        MatchEvent e = MatchEvent.parse(json(
                "{\"eventType\":\"match.started\",\"matchId\":12,\"serverKey\":\"s1\","
                        + "\"occurredAt\":\"2026-11-29T05:18:22.000Z\"}"), "me");
        assertEquals("12", e.matchId);
        assertEquals("s1", e.serverKey);
        assertEquals(1795929502000L, e.at);
    }

    @Test
    public void missingOccurredAtFallsBackToNow() {
        long before = System.currentTimeMillis();
        MatchEvent e = MatchEvent.parse(json("{\"eventType\":\"match.started\"}"), null);
        assertTrue(e.at >= before);
    }

    @Test
    public void picksOwnGameIdFromParticipants() {
        MatchEvent own = MatchEvent.parse(json(
                "{\"eventType\":\"match.started\",\"participantGameIds\":[\"alice\",\"Bob\"]}"), "bob");
        assertEquals("Bob", own.gameId);

        MatchEvent single = MatchEvent.parse(json(
                "{\"eventType\":\"match.started\",\"participantGameIds\":[\"only\"]}"), "nobody");
        assertEquals("only", single.gameId);

        MatchEvent unknown = MatchEvent.parse(json(
                "{\"eventType\":\"match.started\",\"participantGameIds\":[\"alice\",\"bob\"]}"), "carol");
        assertNull(unknown.gameId);
    }

    @Test
    public void exposesMatchStatusAndSnapshotFlag() {
        MatchEvent live = MatchEvent.parse(json(
                "{\"eventType\":\"match.started\",\"seq\":7,\"eventId\":\"evt-1\",\"matchStatus\":\"live\"}"), null);
        assertTrue(live.isLive());
        assertFalse(live.isSnapshot());

        MatchEvent pending = MatchEvent.parse(json(
                "{\"eventType\":\"match.started\",\"seq\":8,\"eventId\":\"evt-2\",\"matchStatus\":\"pending\"}"), null);
        assertFalse(pending.isLive());

        MatchEvent snapshot = MatchEvent.parse(json(
                "{\"eventType\":\"match.started\",\"seq\":0,\"eventId\":\"snapshot-42\",\"matchStatus\":\"live\"}"), null);
        assertTrue(snapshot.isSnapshot());
    }

    @Test
    public void unknownTypeKeepsRawValue() {
        MatchEvent e = MatchEvent.parse(json("{\"eventType\":\"something_new\"}"), null);
        assertEquals(MatchEvent.Type.UNKNOWN, e.type);
        assertEquals("something_new", e.rawType);
    }
}
