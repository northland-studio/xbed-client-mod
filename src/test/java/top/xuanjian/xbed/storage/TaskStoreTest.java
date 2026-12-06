package top.xuanjian.xbed.storage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import top.xuanjian.xbed.match.MatchTask;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TaskStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void roundTripsThroughDisk() throws Exception {
        File dir = new File(tmp.getRoot(), "tasks");
        TaskStore store = new TaskStore(dir);
        MatchTask task = new MatchTask("m-1");
        task.replayPath = "/x/a.mcpr";
        task.status(MatchTask.UploadStatus.READY);
        task.quality(MatchTask.CaptureQuality.FULL);
        store.save(task);

        TaskStore reopened = new TaskStore(dir);
        reopened.load();
        MatchTask loaded = reopened.get("m-1");
        assertNotNull(loaded);
        assertEquals("/x/a.mcpr", loaded.replayPath);
        assertEquals(MatchTask.UploadStatus.READY, loaded.status());
        assertEquals(MatchTask.CaptureQuality.FULL, loaded.quality());
    }

    @Test
    public void sanitizesUnsafeMatchIds() throws Exception {
        File dir = new File(tmp.getRoot(), "tasks");
        TaskStore store = new TaskStore(dir);
        store.save(new MatchTask("../../etc/passwd"));
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        assertNotNull(files);
        assertEquals(1, files.length);
        assertFalse(files[0].getName().contains("/"));
        assertTrue(files[0].getName().startsWith(".._.._etc_passwd"));
    }

    @Test
    public void quarantinesCorruptFileInsteadOfDeleting() throws Exception {
        File dir = new File(tmp.getRoot(), "tasks");
        TaskStore store = new TaskStore(dir);
        File corrupt = new File(dir, "broken.json");
        Files.write(corrupt.toPath(), "{not json".getBytes(StandardCharsets.UTF_8));

        store.load();

        assertFalse(corrupt.exists());
        assertTrue(new File(dir, "broken.json.corrupt").isFile());
        assertNull(store.get("broken"));
    }

    @Test
    public void byStatusAndByStartTime() throws Exception {
        TaskStore store = new TaskStore(new File(tmp.getRoot(), "tasks"));
        MatchTask a = new MatchTask("a");
        a.startedAt = 200;
        a.status(MatchTask.UploadStatus.READY);
        MatchTask b = new MatchTask("b");
        b.startedAt = 100;
        b.status(MatchTask.UploadStatus.SUBMITTED);
        store.save(a);
        store.save(b);

        assertEquals(1, store.byStatus(MatchTask.UploadStatus.READY).size());
        assertEquals("b", store.byStartTime().get(0).matchId);
    }
}
