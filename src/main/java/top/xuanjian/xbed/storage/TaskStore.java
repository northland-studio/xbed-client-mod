package top.xuanjian.xbed.storage;

import com.google.gson.JsonSyntaxException;
import top.xuanjian.xbed.match.MatchTask;
import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Json;
import top.xuanjian.xbed.util.Logs;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 比赛任务持久化。一个比赛一个文件，文件名即 matchId（已做文件名安全替换）。
 * 写入走原子替换，崩溃不会留下半截 JSON。
 */
public class TaskStore {

    private final File dir;
    private final Map<String, MatchTask> cache = new LinkedHashMap<String, MatchTask>();

    public TaskStore(File dir) {
        this.dir = dir;
        Io.ensureDir(dir);
    }

    public File dir() {
        return dir;
    }

    public synchronized void load() {
        cache.clear();
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) {
            return;
        }
        for (File f : files) {
            try {
                MatchTask task = Json.read(f, MatchTask.class);
                if (task != null && task.matchId != null) {
                    cache.put(task.matchId, task);
                }
            } catch (JsonSyntaxException | IOException e) {
                Logs.error("任务文件损坏，已隔离为 .corrupt: " + f.getName(), e);
                // 不删除用户证据元数据，改成重命名隔离，便于事后人工恢复
                File quarantined = new File(f.getParentFile(), f.getName() + ".corrupt");
                try {
                    java.nio.file.Files.move(f.toPath(), quarantined.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException moveFailure) {
                    Logs.error("隔离损坏文件失败: " + f.getName(), moveFailure);
                }
            }
        }
    }

    public synchronized void save(MatchTask task) {
        if (task == null || task.matchId == null) {
            return;
        }
        task.updatedAt = System.currentTimeMillis();
        cache.put(task.matchId, task);
        try {
            Json.write(fileFor(task.matchId), task);
        } catch (IOException e) {
            Logs.error("写入任务失败: " + task.matchId, e);
        }
    }

    public synchronized MatchTask get(String matchId) {
        return cache.get(matchId);
    }

    public synchronized Collection<MatchTask> all() {
        return new ArrayList<MatchTask>(cache.values());
    }

    public synchronized List<MatchTask> byStatus(MatchTask.UploadStatus status) {
        List<MatchTask> out = new ArrayList<MatchTask>();
        for (MatchTask t : cache.values()) {
            if (t.status() == status) {
                out.add(t);
            }
        }
        return out;
    }

    /** 按开始时间排序，用于把切片输出按顺序绑定到比赛。 */
    public synchronized List<MatchTask> byStartTime() {
        List<MatchTask> out = new ArrayList<MatchTask>(cache.values());
        out.sort((a, b) -> Long.compare(a.startedAt, b.startedAt));
        return out;
    }

    private File fileFor(String matchId) {
        String safe = matchId.replaceAll("[^A-Za-z0-9._-]", "_");
        return new File(dir, safe + ".json");
    }
}
