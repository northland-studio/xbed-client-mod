package top.xuanjian.xbed.match;

import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import top.xuanjian.xbed.api.XBedApi;
import top.xuanjian.xbed.auth.AuthManager;
import top.xuanjian.xbed.auth.TokenStore;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.lifecycle.MatchEvent;
import top.xuanjian.xbed.replay.ReplayAdapter;
import top.xuanjian.xbed.replay.ReplayMarkers;
import top.xuanjian.xbed.storage.TaskStore;
import top.xuanjian.xbed.upload.UploadQueue;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MatchManagerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 记录所有标记调用，并模拟录制时间轴前进。 */
    private static class FakeAdapter implements ReplayAdapter {
        final List<String> markers = new ArrayList<String>();
        int duration = 1000;
        final File folder;

        FakeAdapter(File folder) {
            this.folder = folder;
        }

        @Override
        public Probe probe() {
            return new Probe(true, "2.6.24", true, "fake");
        }

        @Override
        public boolean isRecording() {
            return true;
        }

        @Override
        public int currentDuration() {
            return duration;
        }

        @Override
        public boolean addMarker(String name) {
            markers.add(name + "@" + duration);
            return true;
        }

        @Override
        public boolean addMarker(String name, int timeMs) {
            markers.add(name + "@" + timeMs);
            return true;
        }

        @Override
        public File recordingFolder() {
            return folder;
        }

        @Override
        public File rawFolder() {
            return new File(folder, "raw");
        }
    }

    private static class NoopApi implements XBedApi {
        final List<String> intents = new ArrayList<String>();

        @Override
        public JsonObject authStart(String codeChallenge, String deviceHint) {
            return new JsonObject();
        }

        @Override
        public JsonObject authPoll(String state, String codeVerifier, JsonObject device) {
            return new JsonObject();
        }

        @Override
        public JsonObject authRefresh(String refreshToken, JsonObject device) {
            return new JsonObject();
        }

        @Override
        public void authLogout(String accessToken) {
        }

        @Override
        public JsonObject fetchEvents(String cursor, int limit) {
            return new JsonObject();
        }

        @Override
        public void reportIntent(String matchId, String kind) {
            intents.add(matchId + ":" + kind);
        }

        @Override
        public JsonObject uploadEvidence(String matchId, String kind, File file, Map<String, String> extraHeaders) {
            return new JsonObject();
        }
    }

    private final NoopApi api = new NoopApi();

    private MatchManager build(FakeAdapter adapter) {
        ClientConfig config = new ClientConfig();
        TaskStore store = new TaskStore(new File(tmp.getRoot(), "tasks"));
        AuthManager auth = new AuthManager(config, new TokenStore(new File(tmp.getRoot(), "token.json")), api);
        UploadQueue queue = new UploadQueue(api, auth, store, config);
        return new MatchManager(config, store, adapter, queue, api, Runnable::run,
                new File(tmp.getRoot(), "evidence"));
    }

    private static MatchEvent event(MatchEvent.Type type, String matchId) {
        return new MatchEvent(type, matchId, "g", "s", System.currentTimeMillis(), type.name(),
                "live", 1L, "evt-" + matchId + "-" + type.name());
    }

    private static MatchEvent event(MatchEvent.Type type, String matchId, String matchStatus) {
        return new MatchEvent(type, matchId, "g", "s", System.currentTimeMillis(), type.name(),
                matchStatus, 1L, "evt-" + matchId + "-" + type.name());
    }

    @Test
    public void threeMatchesProduceStartCutEndCutSplitEndCut() {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);

        manager.onSessionStart();
        assertEquals(1, adapter.markers.size());
        assertEquals(ReplayMarkers.START_CUT + "@0", adapter.markers.get(0));

        adapter.duration = 30_000;
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));
        assertEquals(ReplayMarkers.END_CUT + "@30000", adapter.markers.get(1));

        adapter.duration = 100_000;
        manager.onEvent(event(MatchEvent.Type.MATCH_END, "m1"));
        assertEquals(ReplayMarkers.START_CUT + "@100000", adapter.markers.get(2));

        adapter.duration = 110_000;
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m2"));
        // 第二场开始前必须补 SPLIT，且时间戳严格大于上一个剪切点
        assertEquals(ReplayMarkers.SPLIT + "@100001", adapter.markers.get(3));
        assertEquals(ReplayMarkers.END_CUT + "@110000", adapter.markers.get(4));

        adapter.duration = 170_000;
        manager.onEvent(event(MatchEvent.Type.MATCH_END, "m2"));
        assertEquals(ReplayMarkers.START_CUT + "@170000", adapter.markers.get(5));

        Collection<MatchTask> tasks = manager.allTasks();
        assertEquals(2, tasks.size());
        for (MatchTask t : tasks) {
            assertEquals(MatchTask.UploadStatus.WAITING_REPLAY, t.status());
            assertEquals(MatchTask.CaptureQuality.FULL, t.quality());
        }
        assertNull("比赛结束后没有进行中的任务", manager.currentTask());
        manager.shutdown();
    }

    @Test
    public void missingEndEventClosesPreviousAsPartialBeforeStartingNext() {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);

        manager.onSessionStart();
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));
        adapter.duration = 60_000;
        // 直接开始第二场（第一场结束事件丢了）
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m2"));

        Collection<MatchTask> tasks = manager.allTasks();
        assertEquals(2, tasks.size());
        MatchTask m1 = manager.findTask("m1");
        assertNotNull(m1);
        assertEquals(MatchTask.CaptureQuality.PARTIAL, m1.quality());
        assertTrue(m1.note.contains("缺少结束事件"));
        assertTrue(m1.recordingAbnormal);

        MatchTask m2 = manager.currentTask();
        assertNotNull(m2);
        assertEquals("m2", m2.matchId);
        manager.shutdown();
    }

    @Test
    public void eventsBeforeSessionStartAreIgnored() {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "ghost"));
        assertTrue(manager.allTasks().isEmpty());
        assertTrue(adapter.markers.isEmpty());
        manager.shutdown();
    }

    @Test
    public void abortClosesCurrentAsPartial() {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);
        manager.onSessionStart();
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));
        manager.onEvent(event(MatchEvent.Type.MATCH_ABORT, "m1"));

        MatchTask t = manager.findTask("m1");
        assertNotNull(t);
        assertEquals(MatchTask.CaptureQuality.PARTIAL, t.quality());
        assertNull(manager.currentTask());
        manager.shutdown();
    }

    @Test
    public void nonLiveMatchStartIsIgnored() {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);
        manager.onSessionStart();
        int markersAfterSession = adapter.markers.size();

        manager.onEvent(event(MatchEvent.Type.MATCH_START, "pending-1", "pending"));

        assertEquals(markersAfterSession, adapter.markers.size());
        assertTrue(manager.allTasks().isEmpty());
        assertNull(manager.currentTask());
        manager.shutdown();
    }

    @Test
    public void repeatedSnapshotDoesNotReopenFinishedMatch() {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);
        manager.onSessionStart();
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));
        manager.onEvent(event(MatchEvent.Type.MATCH_END, "m1"));
        int markersAfterEnd = adapter.markers.size();

        // cursor=0 时服务端每轮重发快照
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));

        assertEquals(markersAfterEnd, adapter.markers.size());
        assertEquals(1, manager.allTasks().size());
        assertNull(manager.currentTask());
        manager.shutdown();
    }

    @Test
    public void snapshotForRunningMatchDoesNotRestartRecording() {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);
        manager.onSessionStart();
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));
        int markersAfterStart = adapter.markers.size();

        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));

        assertEquals(markersAfterStart, adapter.markers.size());
        assertEquals(1, manager.allTasks().size());
        assertNotNull(manager.currentTask());
        manager.shutdown();
    }

    @Test
    public void reportsReplayIntentAfterMatchEnds() throws Exception {
        FakeAdapter adapter = new FakeAdapter(tmp.getRoot());
        MatchManager manager = build(adapter);
        manager.onSessionStart();
        manager.onEvent(event(MatchEvent.Type.MATCH_START, "m1"));
        manager.onEvent(event(MatchEvent.Type.MATCH_END, "m1"));

        // 意向登记在 io 线程里发，等它落地
        long deadline = System.currentTimeMillis() + 5000L;
        while (api.intents.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L);
        }
        assertEquals(1, api.intents.size());
        assertEquals("m1:replay", api.intents.get(0));
        manager.shutdown();
    }
}
