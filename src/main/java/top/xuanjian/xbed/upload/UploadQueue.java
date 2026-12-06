package top.xuanjian.xbed.upload;

import top.xuanjian.xbed.api.ApiException;
import top.xuanjian.xbed.api.XBedApi;
import top.xuanjian.xbed.auth.AuthManager;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.match.MatchTask;
import top.xuanjian.xbed.storage.TaskStore;
import top.xuanjian.xbed.util.Logs;

import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 上传队列：后台单线程串行上传，指数退避；同一类型重复上传由服务端按「覆盖当前版本」处理。
 *
 * <p>硬性约束：上传失败**绝不删除**本地证据；重启后按 uploadStatus/nextAttemptAt 继续；
 * 上一场还在上传时不影响下一场开始录制（任务彼此独立）。</p>
 */
public class UploadQueue {

    public interface Listener {
        void onQueueChanged();
    }

    private final XBedApi api;
    private final AuthManager auth;
    private final TaskStore store;
    private final ClientConfig config;
    private final RetryPolicy retryPolicy;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "xbed-upload");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean running;
    private Thread thread;
    private volatile Listener listener;
    private volatile String lastResult = "尚未上传";
    private volatile long lastResultAt;

    public UploadQueue(XBedApi api, AuthManager auth, TaskStore store, ClientConfig config) {
        this.api = api;
        this.auth = auth;
        this.store = store;
        this.config = config;
        this.retryPolicy = new RetryPolicy(config.upload.initialBackoffMs, config.upload.maxBackoffMs,
                config.upload.maxAttempts);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public String lastResult() {
        return lastResult;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        // 崩溃恢复：上次停在 UPLOADING 的任务重新排队
        for (MatchTask task : store.all()) {
            if (task.status() == MatchTask.UploadStatus.UPLOADING) {
                task.status(MatchTask.UploadStatus.READY);
                store.save(task);
            }
        }
        thread = new Thread(this::loop, "xbed-upload-tick");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void loop() {
        while (running) {
            try {
                pump();
                Thread.sleep(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                Logs.error("上传调度异常", t);
            }
        }
    }

    private void pump() {
        if (!config.capture.autoUpload || !config.isApiConfigured()) {
            return;
        }
        if (auth.state() != AuthManager.State.AUTHORIZED) {
            return;
        }
        long now = System.currentTimeMillis();
        List<MatchTask> pending = new ArrayList<MatchTask>();
        for (MatchTask t : store.all()) {
            MatchTask.UploadStatus s = t.status();
            if ((s == MatchTask.UploadStatus.READY || s == MatchTask.UploadStatus.FAILED_RETRYABLE)
                    && t.nextAttemptAt <= now) {
                pending.add(t);
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        for (final MatchTask task : pending) {
            worker.submit(() -> upload(task));
        }
    }

    private void upload(MatchTask task) {
        task.status(MatchTask.UploadStatus.UPLOADING);
        store.save(task);
        notifyListener();
        try {
            if (task.hasReplay() && !task.replaySubmitted) {
                File replay = new File(task.replayPath);
                if (!replay.isFile()) {
                    fail(task, "回放文件丢失: " + task.replayPath, false);
                    return;
                }
                task.replaySha256 = task.replaySha256 != null ? task.replaySha256 : sha(replay);
                api.uploadEvidence(task.matchId, "replay", replay, auditHeaders(task));
                task.replaySubmitted = true;
                task.replayUploads++;
                store.save(task);
                Logs.info("回放上传成功: {}", task.matchId);
            }
            if (task.hasLog() && !task.logSubmitted) {
                File log = new File(task.logPath);
                if (!log.isFile()) {
                    fail(task, "日志文件丢失: " + task.logPath, false);
                    return;
                }
                task.logSha256 = task.logSha256 != null ? task.logSha256 : sha(log);
                api.uploadEvidence(task.matchId, "log", log, auditHeaders(task));
                task.logSubmitted = true;
                task.logUploads++;
                store.save(task);
                Logs.info("日志上传成功: {}", task.matchId);
            }
            task.status(MatchTask.UploadStatus.SUBMITTED);
            store.save(task);
            lastResult = "已提交 " + task.matchId;
            lastResultAt = System.currentTimeMillis();
        } catch (ApiException e) {
            if (e.authFailure) {
                task.status(MatchTask.UploadStatus.BLOCKED_AUTH);
                task.note = "授权失效: " + e.getMessage();
                store.save(task);
                lastResult = "授权失效，上传暂停";
                lastResultAt = System.currentTimeMillis();
                return;
            }
            int attempts = task.replayUploads + task.logUploads;
            if (e.retryable && !retryPolicy.exhausted(attempts)) {
                long delay = retryPolicy.delayFor(attempts + 1);
                task.nextAttemptAt = System.currentTimeMillis() + delay;
                task.status(MatchTask.UploadStatus.FAILED_RETRYABLE);
                task.note = "第 " + (attempts + 1) + " 次失败，重试中: " + e.getMessage();
                lastResult = "上传失败，将重试（" + delay + "ms）";
            } else {
                task.status(MatchTask.UploadStatus.FAILED_FINAL);
                task.note = "最终失败: " + e.getMessage();
                lastResult = "上传最终失败: " + task.matchId;
            }
            lastResultAt = System.currentTimeMillis();
            store.save(task);
            Logs.warn("上传失败 {}: {}", task.matchId, e.getMessage());
        } catch (Throwable t) {
            fail(task, "上传异常: " + t, true);
            Logs.error("上传异常 " + task.matchId, t);
        } finally {
            notifyListener();
        }
    }

    private void fail(MatchTask task, String note, boolean retryable) {
        task.note = note;
        task.status(retryable ? MatchTask.UploadStatus.FAILED_RETRYABLE : MatchTask.UploadStatus.FAILED_FINAL);
        if (retryable) {
            task.nextAttemptAt = System.currentTimeMillis() + retryPolicy.delayFor(1);
        }
        store.save(task);
        lastResult = note;
        lastResultAt = System.currentTimeMillis();
        notifyListener();
    }

    private static String sha(File f) {
        try {
            return top.xuanjian.xbed.util.Io.sha256(f);
        } catch (Exception e) {
            return "";
        }
    }

    /** 服务端只把这些头当展示信息，逾期判定仍以 matches.ended_at 为准。 */
    private static Map<String, String> auditHeaders(MatchTask task) {
        Map<String, String> headers = new HashMap<String, String>();
        if (task.startedAt > 0) {
            headers.put("X-XBed-Captured-Start", Instant.ofEpochMilli(task.startedAt).toString());
        }
        if (task.endedAt > 0) {
            headers.put("X-XBed-Captured-End", Instant.ofEpochMilli(task.endedAt).toString());
        }
        if (task.logIntegrity != null && !task.logIntegrity.isEmpty()) {
            headers.put("X-XBed-Log-Integrity", task.logIntegrity);
        }
        if (task.recordingAbnormal) {
            headers.put("X-XBed-Recording-Abnormal", "1");
        }
        return headers;
    }

    private void notifyListener() {
        Listener l = listener;
        if (l != null) {
            try {
                l.onQueueChanged();
            } catch (Throwable ignored) {
                // 界面异常不应影响上传
            }
        }
    }

    public long lastResultAt() {
        return lastResultAt;
    }
}
