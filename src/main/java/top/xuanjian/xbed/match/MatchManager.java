package top.xuanjian.xbed.match;

import top.xuanjian.xbed.api.ApiException;
import top.xuanjian.xbed.api.XBedApi;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.evidence.LogCollector;
import top.xuanjian.xbed.lifecycle.MatchEvent;
import top.xuanjian.xbed.replay.ReplayAdapter;
import top.xuanjian.xbed.replay.ReplayMarkers;
import top.xuanjian.xbed.replay.ReplayOutputs;
import top.xuanjian.xbed.storage.TaskStore;
import top.xuanjian.xbed.upload.UploadQueue;
import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Logs;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 比赛状态机：把 XBed 生命周期事件翻译成 ReplayMod 标记 + 本地任务。
 *
 * <p>标记序列严格按 docs/REPLAYMOD-COMPAT.md §4：
 * <pre>
 * 进服           START_CUT @0
 * 比赛开始        (SPLIT @prevEnd+1) + END_CUT
 * 比赛结束        START_CUT
 * 断线            等待后处理 → 按顺序绑定输出到任务
 * </pre>
 * 所有标记调用都回到主线程执行。</p>
 */
public class MatchManager {

    public enum UiState {
        DISCONNECTED,
        IN_SERVER,
        WAITING_MATCH,
        RECORDING,
        CUTTING,
        UPLOADING,
        ERROR
    }

    private final ClientConfig config;
    private final TaskStore store;
    private final ReplayAdapter replay;
    private final UploadQueue uploadQueue;
    private final XBedApi api;
    private final Scheduler scheduler;
    private final File evidenceDir;

    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "xbed-match-io");
        t.setDaemon(true);
        return t;
    });

    private volatile UiState state = UiState.DISCONNECTED;
    private volatile String statusDetail = "";

    private MatchTask current;
    private LogCollector.Mark logMark;
    private int lastCutAt = 0;
    private boolean pendingSplit;
    private boolean inSession;

    private Set<String> baseline;
    private final List<MatchTask> awaitingReplay = new ArrayList<MatchTask>();

    public MatchManager(ClientConfig config, TaskStore store, ReplayAdapter replay,
                        UploadQueue uploadQueue, XBedApi api, Scheduler scheduler, File evidenceDir) {
        this.config = config;
        this.store = store;
        this.replay = replay;
        this.uploadQueue = uploadQueue;
        this.api = api;
        this.scheduler = scheduler;
        this.evidenceDir = evidenceDir;
        Io.ensureDir(evidenceDir);
    }

    public UiState state() {
        return state;
    }

    public String statusDetail() {
        return statusDetail;
    }

    public MatchTask currentTask() {
        return current;
    }

    /** 所有已落盘任务（快照），供 HUD 与测试读取。 */
    public java.util.Collection<MatchTask> allTasks() {
        return store.all();
    }

    public MatchTask findTask(String matchId) {
        return store.get(matchId);
    }

    // ------------------------------------------------------------------ session

    /** 进入服务器（Forge 的 ClientConnectedToServerEvent 之后调用）。 */
    public void onSessionStart() {
        inSession = true;
        lastCutAt = 0;
        pendingSplit = false;
        awaitingReplay.clear();
        baseline = ReplayOutputs.snapshot(replay.recordingFolder());

        if (!replay.probe().usable()) {
            state = UiState.ERROR;
            statusDetail = "ReplayMod 不可用，无法录制";
            Logs.warn("ReplayMod 不可用: {}", replay.probe().detail);
            return;
        }

        // 大厅内容永不进入证据：从 0 处开始剪切
        scheduler.runOnMainThread(() -> replay.addMarker(ReplayMarkers.START_CUT, 0));
        state = UiState.WAITING_MATCH;
        statusDetail = "已连接，等待比赛";
    }

    public void onSessionEnd() {
        if (!inSession) {
            return;
        }
        inSession = false;
        if (current != null) {
            closeMatch("断线时比赛尚未结束", MatchTask.CaptureQuality.PARTIAL, true);
        }
        final int expected = awaitingReplay.size();
        state = UiState.CUTTING;
        statusDetail = "等待 ReplayMod 切片（" + expected + " 场）";
        if (expected == 0) {
            state = UiState.DISCONNECTED;
            return;
        }
        io.submit(() -> collectOutputs(expected));
    }

    // ------------------------------------------------------------------ events

    public void onEvent(MatchEvent event) {
        if (!inSession) {
            return;
        }
        switch (event.type) {
            case MATCH_START:
                onMatchStart(event);
                break;
            case MATCH_END:
                onMatchEnd(event);
                break;
            case MATCH_ABORT:
                if (current != null) {
                    closeMatch("服务端判定比赛异常中止", MatchTask.CaptureQuality.PARTIAL, true);
                }
                state = UiState.WAITING_MATCH;
                break;
            default:
                break;
        }
    }

    private void onMatchStart(MatchEvent event) {
        // 只有服务端标为 live 的比赛才允许开录：pending 是已结束待审核，误开会被快照反复触发
        if (!event.isLive()) {
            Logs.info("忽略非进行中的比赛开始事件（matchStatus={}）: {}", event.matchStatus, event.matchId);
            return;
        }
        // cursor=0 时服务端每轮都会重发快照，按 matchId 去重
        MatchTask known = event.matchId == null ? null : store.get(event.matchId);
        if (known != null && known.endedAt > 0) {
            Logs.info("忽略已结束比赛的重复开始事件: {}", event.matchId);
            return;
        }
        if (current != null && event.matchId != null && event.matchId.equals(current.matchId)) {
            Logs.info("忽略正在进行比赛的重复开始事件: {}", event.matchId);
            return;
        }
        if (current != null) {
            // 上一场没收到结束事件：按部分证据收尾，绝不把两场混进一份
            closeMatch("上一场缺少结束事件", MatchTask.CaptureQuality.PARTIAL, true);
        }
        // 与官方 GuiRecordingControls 一致：SPLIT 取「上一个剪切点 +1ms」，
        // 且必须严格早于本次 END_CUT，否则同毫秒的标记顺序未定义（markers 存 HashSet）。
        final int now = Math.max(0, replay.currentDuration());
        final int splitAt = lastCutAt + 1;
        final boolean split = pendingSplit && splitAt < now;
        scheduler.runOnMainThread(() -> {
            if (split) {
                replay.addMarker(ReplayMarkers.SPLIT, splitAt);
            }
            replay.addMarker(ReplayMarkers.END_CUT);
        });
        pendingSplit = false;

        MatchTask task = new MatchTask(event.matchId != null ? event.matchId : "local-" + System.currentTimeMillis());
        task.gameId = event.gameId;
        task.serverKey = event.serverKey;
        task.startedAt = event.at > 0 ? event.at : System.currentTimeMillis();
        task.markerStart = replay.currentDuration();
        task.status(MatchTask.UploadStatus.WAITING_REPLAY);
        task.quality(MatchTask.CaptureQuality.PARTIAL);
        task.note = "录制中";
        store.save(task);

        current = task;
        logMark = new LogCollector(logFile(), config.capture.maxLogBytes).mark();
        state = UiState.RECORDING;
        statusDetail = "录制中: " + task.matchId;
    }

    private void onMatchEnd(MatchEvent event) {
        if (current == null) {
            Logs.warn("收到比赛结束事件但没有进行中的比赛（客户端可能错过了开始事件）");
            return;
        }
        scheduler.runOnMainThread(() -> replay.addMarker(ReplayMarkers.START_CUT));
        closeMatch("正常结束", MatchTask.CaptureQuality.FULL, false);
        state = UiState.CUTTING;
        statusDetail = "比赛结束，等待切片";
    }

    /** 收尾当前比赛：写日志切片、落盘任务。 */
    private void closeMatch(String note, MatchTask.CaptureQuality quality, boolean forcePartial) {
        MatchTask task = current;
        if (task == null) {
            return;
        }
        current = null;
        task.endedAt = System.currentTimeMillis();
        task.markerEnd = replay.currentDuration();
        task.quality(forcePartial ? MatchTask.CaptureQuality.PARTIAL : quality);
        task.recordingAbnormal = forcePartial;
        task.note = note;

        if (config.capture.logCapture) {
            sliceLog(task);
        }

        task.status(MatchTask.UploadStatus.WAITING_REPLAY);
        store.save(task);
        awaitingReplay.add(task);
        lastCutAt = Math.max(lastCutAt, Math.max(0, task.markerEnd));
        pendingSplit = true;

        // 服务端只在比赛结束后才接受意向登记（宽限期从 ended_at 起算），切片来不及渲染时靠它兜底
        final String matchId = task.matchId;
        final boolean withLog = config.capture.logCapture;
        io.submit(() -> reportIntent(matchId, withLog));
    }

    private void sliceLog(MatchTask task) {
        if (logMark == null) {
            task.quality(MatchTask.CaptureQuality.PARTIAL);
            task.note = task.note + "；日志不可用";
            return;
        }
        File out = new File(evidenceDir, task.matchId.replaceAll("[^A-Za-z0-9._-]", "_") + ".log");
        LogCollector collector = new LogCollector(new File(logMark.path), config.capture.maxLogBytes);
        LogCollector.Slice slice = collector.sliceTo(out, logMark);
        task.logIntegrity = slice.complete ? "complete" : "truncated";
        if (slice.complete && slice.bytes > 0) {
            task.logPath = out.getAbsolutePath();
            task.logSha256 = ReplayOutputs.sha256OrNull(out);
        } else {
            task.quality(MatchTask.CaptureQuality.PARTIAL);
            task.note = task.note + "；日志" + slice.note;
            Logs.warn("日志切片不完整: {}", slice.note);
        }
        logMark = null;
    }

    // ------------------------------------------------------------------ outputs

    private void collectOutputs(int expected) {
        try {
            File dir = replay.recordingFolder();
            List<File> outputs = ReplayOutputs.awaitNew(dir, baseline, expected, 180_000L, 2000L);
            Logs.info("切片完成：期望 {}，实际 {}", String.valueOf(expected), String.valueOf(outputs.size()));

            // 插入顺序 = 比赛发生顺序 = ReplayMod 后缀顺序（RM 按切分顺序命名 _0/_1/_2）
            List<MatchTask> tasks = new ArrayList<MatchTask>(awaitingReplay);

            int bound = Math.min(tasks.size(), outputs.size());
            for (int i = 0; i < bound; i++) {
                MatchTask task = tasks.get(i);
                File file = outputs.get(i);
                if (!ReplayOutputs.isValidMcpr(file)) {
                    task.quality(MatchTask.CaptureQuality.PARTIAL);
                    task.note = "切片文件校验失败: " + file.getName();
                    task.status(MatchTask.UploadStatus.FAILED_FINAL);
                    store.save(task);
                    continue;
                }
                task.replayPath = file.getAbsolutePath();
                task.replaySha256 = ReplayOutputs.sha256OrNull(file);
                task.note = "切片: " + file.getName() + " (" + ReplayOutputs.durationOf(file) + "ms)";
                task.status(MatchTask.UploadStatus.READY);
                store.save(task);
            }
            for (int i = bound; i < tasks.size(); i++) {
                MatchTask task = tasks.get(i);
                task.quality(MatchTask.CaptureQuality.PARTIAL);
                task.note = "未产出对应切片（RM 标记不足或被裁剪）";
                task.status(MatchTask.UploadStatus.NO_OUTPUT);
                store.save(task);
            }

            awaitingReplay.clear();
            state = outputs.isEmpty() ? UiState.DISCONNECTED : UiState.UPLOADING;
            statusDetail = outputs.isEmpty() ? "没有产出切片" : "已产出 " + outputs.size() + " 份回放，开始上传";
        } catch (Throwable t) {
            Logs.error("收集切片失败", t);
            state = UiState.ERROR;
            statusDetail = "切片收集失败: " + t.getMessage();
        }
    }

    // ------------------------------------------------------------------ helpers

    private void reportIntent(String matchId, boolean withLog) {
        sendIntent(matchId, "replay");
        if (withLog) {
            // 意向的 kind 是 latest_log，上传路径段是 log，两者不一样
            sendIntent(matchId, "latest_log");
        }
    }

    private void sendIntent(String matchId, String kind) {
        try {
            api.reportIntent(matchId, kind);
        } catch (ApiException e) {
            Logs.warn("提交证据意向失败（不影响录制）: kind={} {}", kind, e.getMessage());
        } catch (Throwable t) {
            Logs.warn("提交证据意向异常: kind=" + kind + " " + t.toString());
        }
    }

    private File logFile() {
        File override = config.resolveLogDirOverride();
        if (override != null) {
            return new File(override, "latest.log");
        }
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            if (mc != null && mc.mcDataDir != null) {
                return new File(new File(mc.mcDataDir, "logs"), "latest.log");
            }
        } catch (Throwable ignored) {
            // 非客户端环境
        }
        return new File("logs/latest.log");
    }

    public void shutdown() {
        io.shutdownNow();
    }

    /** 供 HUD 使用的单行状态。 */
    public String statusLine() {
        String detail = statusDetail;
        return state.name() + (detail == null || detail.isEmpty() ? "" : " · " + detail);
    }

    private void saveQuietly(MatchTask task) {
        try {
            store.save(task);
        } catch (RuntimeException e) {
            Logs.error("保存任务失败", e);
        }
    }
}
