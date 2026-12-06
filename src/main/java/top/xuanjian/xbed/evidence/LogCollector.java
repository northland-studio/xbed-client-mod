package top.xuanjian.xbed.evidence;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * 日志采集：按**字节偏移量**从当前 Minecraft 实例日志中切片，只取比赛窗口内的新增内容。
 *
 * <p>不假设日志目录一定是 .minecraft（由调用方解析后传入）。
 * 日志轮转、文件丢失、读取失败、超限都会返回 {@code complete=false} 并写明原因，
 * 由上层把该场标记为 PARTIAL，不做任何"猜补"。</p>
 */
public class LogCollector {

    private final File logFile;
    private final long maxBytes;

    public LogCollector(File logFile, long maxBytes) {
        this.logFile = logFile;
        this.maxBytes = maxBytes;
    }

    public File logFile() {
        return logFile;
    }

    public boolean available() {
        return logFile != null && logFile.isFile() && logFile.canRead();
    }

    /** 比赛开始时的锚点。 */
    public static class Mark {
        public final String path;
        public final long offset;

        public Mark(String path, long offset) {
            this.path = path;
            this.offset = offset;
        }
    }

    public Mark mark() {
        if (!available()) {
            return null;
        }
        return new Mark(logFile.getAbsolutePath(), logFile.length());
    }

    public static class Slice {
        public final boolean complete;
        public final long bytes;
        public final String note;

        Slice(boolean complete, long bytes, String note) {
            this.complete = complete;
            this.bytes = bytes;
            this.note = note;
        }
    }

    /**
     * 把 [mark, 当前末尾] 区间复制到 out。
     *
     * <p>若日志被轮转（当前文件比锚点还短）或读取失败，返回不完整并给出原因。</p>
     */
    public Slice sliceTo(File out, Mark mark) {
        if (mark == null) {
            return new Slice(false, 0, "比赛开始时日志不可用");
        }
        if (!available()) {
            return new Slice(false, 0, "切片时日志文件已消失");
        }
        if (logFile.length() < mark.offset) {
            return new Slice(false, 0, "日志发生轮转，起点偏移已失效");
        }
        long end = logFile.length();
        long length = end - mark.offset;
        if (length <= 0) {
            return new Slice(false, 0, "比赛窗口内没有日志写入");
        }
        boolean truncated = length > maxBytes;
        long copyLen = Math.min(length, Math.max(0L, maxBytes));

        try (RandomAccessFile in = new RandomAccessFile(logFile, "r");
             RandomAccessFile target = new RandomAccessFile(out, "rw")) {
            target.setLength(0);
            in.seek(mark.offset);
            byte[] buf = new byte[64 * 1024];
            long remaining = copyLen;
            while (remaining > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (n <= 0) {
                    break;
                }
                target.write(buf, 0, n);
                remaining -= n;
            }
            return new Slice(!truncated, copyLen,
                    truncated ? "日志超过上限 " + maxBytes + " 字节，已截断" : "ok");
        } catch (IOException e) {
            return new Slice(false, 0, "读取日志失败: " + e.getMessage());
        }
    }
}
