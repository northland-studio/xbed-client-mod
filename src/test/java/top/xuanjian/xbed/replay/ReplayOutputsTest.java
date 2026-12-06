package top.xuanjian.xbed.replay;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReplayOutputsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File mcpr(String name, int duration) throws Exception {
        File f = new File(tmp.getRoot(), name);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f))) {
            zip.putNextEntry(new ZipEntry("metaData.json"));
            zip.write(("{\"duration\":" + duration + ",\"fileFormat\":\"MCPR\",\"fileFormatVersion\":14}")
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("recording.tmcpr"));
            zip.write(new byte[128]);
            zip.closeEntry();
        }
        return f;
    }

    @Test
    public void validatesRealLookingMcpr() throws Exception {
        File good = mcpr("a_0.mcpr", 61000);
        assertTrue(ReplayOutputs.isValidMcpr(good));
        assertEquals(61000, ReplayOutputs.durationOf(good));
    }

    @Test
    public void rejectsNonZipAndZipWithoutMetadata() throws Exception {
        File bogus = tmp.newFile("bogus.mcpr");
        assertFalse(ReplayOutputs.isValidMcpr(bogus));

        File noMeta = new File(tmp.getRoot(), "no_meta.mcpr");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(noMeta))) {
            zip.putNextEntry(new ZipEntry("recording.tmcpr"));
            zip.write(new byte[256]);
            zip.closeEntry();
        }
        assertFalse(ReplayOutputs.isValidMcpr(noMeta));
        assertEquals(-1, ReplayOutputs.durationOf(noMeta));
        assertFalse(ReplayOutputs.isValidMcpr(new File(tmp.getRoot(), "missing.mcpr")));
    }

    @Test
    public void diffAgainstBaselineAndSortBySuffix() throws Exception {
        mcpr("old_0.mcpr", 1);
        Set<String> baseline = ReplayOutputs.snapshot(tmp.getRoot());

        mcpr("new_2.mcpr", 3);
        mcpr("new_0.mcpr", 1);
        mcpr("new_1.mcpr", 2);

        List<File> fresh = ReplayOutputs.newFiles(tmp.getRoot(), new HashSet<String>(baseline));
        assertEquals(3, fresh.size());
        assertEquals("new_0.mcpr", fresh.get(0).getName());
        assertEquals("new_1.mcpr", fresh.get(1).getName());
        assertEquals("new_2.mcpr", fresh.get(2).getName());
    }

    @Test
    public void awaitNewReturnsWhenStable() throws Exception {
        mcpr("s_0.mcpr", 1000);
        List<File> found = ReplayOutputs.awaitNew(tmp.getRoot(), new HashSet<String>(), 1, 5000L, 200L);
        assertEquals(1, found.size());
        assertEquals("s_0.mcpr", found.get(0).getName());
    }

    @Test
    public void awaitNewTimesOutWithoutValidFiles() throws Exception {
        File broken = tmp.newFile("broken_0.mcpr");
        assertNotNull(broken);
        long start = System.currentTimeMillis();
        List<File> found = ReplayOutputs.awaitNew(tmp.getRoot(), new HashSet<String>(), 1, 1200L, 200L);
        assertTrue(found.isEmpty());
        assertTrue(System.currentTimeMillis() - start >= 1000L);
    }
}
