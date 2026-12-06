package top.xuanjian.xbed.evidence;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LogCollectorTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void append(File f, String text) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f, true)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void slicesOnlyTheWindowSinceMark() throws Exception {
        File log = tmp.newFile("latest.log");
        append(log, "[before] 大厅日志\n");

        LogCollector collector = new LogCollector(log, 1024 * 1024L);
        LogCollector.Mark mark = collector.mark();
        assertEquals(log.length(), mark.offset);

        append(log, "[match] 第一场开始\n[ERROR] 某模组报错\n");
        File out = new File(tmp.getRoot(), "m1.log");
        LogCollector.Slice slice = collector.sliceTo(out, mark);

        assertTrue(slice.complete);
        String text = new String(java.nio.file.Files.readAllBytes(out.toPath()), StandardCharsets.UTF_8);
        assertFalse(text.contains("[before]"));
        assertTrue(text.contains("第一场开始"));
        assertTrue(text.contains("某模组报错"));
    }

    @Test
    public void rotationInvalidatesMark() throws Exception {
        File log = tmp.newFile("latest.log");
        append(log, "0123456789");
        LogCollector collector = new LogCollector(log, 1024L);
        LogCollector.Mark mark = collector.mark();

        // 模拟轮转后同名文件被重写（变短）
        try (FileOutputStream out = new FileOutputStream(log, false)) {
            out.write("new".getBytes(StandardCharsets.UTF_8));
        }
        LogCollector.Slice slice = collector.sliceTo(new File(tmp.getRoot(), "out.log"), mark);
        assertFalse(slice.complete);
        assertTrue(slice.note.contains("轮转"));
    }

    @Test
    public void truncatesAtMaxBytes() throws Exception {
        File log = tmp.newFile("latest.log");
        LogCollector collector = new LogCollector(log, 10L);
        LogCollector.Mark mark = collector.mark();
        append(log, "0123456789ABCDEF");
        File out = new File(tmp.getRoot(), "out.log");
        LogCollector.Slice slice = collector.sliceTo(out, mark);
        assertFalse(slice.complete);
        assertEquals(10L, out.length());
    }

    @Test
    public void noWriteInWindowIsReportedAsIncomplete() throws Exception {
        File log = tmp.newFile("latest.log");
        append(log, "x");
        LogCollector collector = new LogCollector(log, 1024L);
        LogCollector.Mark mark = collector.mark();
        LogCollector.Slice slice = collector.sliceTo(new File(tmp.getRoot(), "out.log"), mark);
        assertFalse(slice.complete);
        assertTrue(slice.note.contains("没有日志写入"));
    }

    @Test
    public void missingLogIsHandled() {
        LogCollector collector = new LogCollector(new File(tmp.getRoot(), "nope.log"), 1024L);
        assertFalse(collector.available());
        assertFalse(collector.sliceTo(new File(tmp.getRoot(), "out.log"), null).complete);
    }
}
