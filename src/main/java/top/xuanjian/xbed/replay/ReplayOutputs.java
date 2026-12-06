package top.xuanjian.xbed.replay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Logs;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 回放产物发现与校验。
 *
 * <p>ReplayMod 的切片是断线之后异步完成的，所以**不能**假设文件立刻存在：
 * 这里按「目录基线差集 + 大小稳定 + zip 可解析」来判定一份 .mcpr 已经写完。</p>
 */
public final class ReplayOutputs {

    private static final Pattern SUFFIX = Pattern.compile("_(\\d+)\\.mcpr$");

    private ReplayOutputs() {
    }

    public static Set<String> snapshot(File dir) {
        Set<String> names = new HashSet<String>();
        File[] files = dir == null ? null : dir.listFiles();
        if (files != null) {
            for (File f : files) {
                names.add(f.getName());
            }
        }
        return names;
    }

    public static List<File> newFiles(File dir, Set<String> baseline) {
        List<File> out = new ArrayList<File>();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) {
            return out;
        }
        for (File f : files) {
            if (!f.isFile() || !f.getName().toLowerCase().endsWith(".mcpr")) {
                continue;
            }
            if (baseline != null && baseline.contains(f.getName())) {
                continue;
            }
            out.add(f);
        }
        Collections.sort(out, bySuffix());
        return out;
    }

    /** 按 `_0/_1/_2` 数字后缀排序；无后缀视为 0。 */
    public static Comparator<File> bySuffix() {
        return new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Integer.compare(suffixOf(a), suffixOf(b));
            }
        };
    }

    public static int suffixOf(File f) {
        Matcher m = SUFFIX.matcher(f.getName());
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** .mcpr 是 zip，至少应包含 metaData.json。 */
    public static boolean isValidMcpr(File file) {
        if (file == null || !file.isFile() || file.length() < 64) {
            return false;
        }
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry meta = zip.getEntry("metaData.json");
            if (meta == null) {
                return false;
            }
            try (InputStream in = zip.getInputStream(meta)) {
                JsonObject obj = new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                return obj.has("duration");
            }
        } catch (Exception e) {
            return false;
        }
    }

    public static int durationOf(File file) {
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry meta = zip.getEntry("metaData.json");
            if (meta == null) {
                return -1;
            }
            try (InputStream in = zip.getInputStream(meta)) {
                JsonObject obj = new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                return obj.has("duration") ? obj.get("duration").getAsInt() : -1;
            }
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * 等待切片产出。
     *
     * @param expected  期望数量（未知时传 <0，仅等待"稳定"）
     * @param timeoutMs 总超时
     * @param stableMs  文件大小保持不变的时长
     */
    public static List<File> awaitNew(File dir, Set<String> baseline, int expected, long timeoutMs, long stableMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        long lastChange = System.currentTimeMillis();
        java.util.Map<String, Long> sizes = new java.util.HashMap<String, Long>();
        List<File> ready = new ArrayList<File>();

        while (System.currentTimeMillis() < deadline) {
            List<File> candidates = newFiles(dir, baseline);
            ready.clear();
            boolean changed = false;
            for (File f : candidates) {
                long size = f.length();
                Long prev = sizes.get(f.getName());
                if (prev == null || prev.longValue() != size) {
                    sizes.put(f.getName(), size);
                    changed = true;
                }
                if (size > 0 && isValidMcpr(f)) {
                    ready.add(f);
                }
            }
            if (changed) {
                lastChange = System.currentTimeMillis();
            }
            boolean stable = System.currentTimeMillis() - lastChange >= stableMs;
            if (!ready.isEmpty() && stable && (expected < 0 || ready.size() >= expected)) {
                return new ArrayList<File>(ready);
            }
            try {
                Thread.sleep(400L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Logs.warn("等待切片超时：已就绪 {} 份（期望 {}）", String.valueOf(ready.size()), String.valueOf(expected));
        return new ArrayList<File>(ready);
    }

    public static String sha256OrNull(File f) {
        try {
            return Io.sha256(f);
        } catch (Exception e) {
            return null;
        }
    }
}
