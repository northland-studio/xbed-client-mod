package top.xuanjian.xbed.match;

/**
 * 一场比赛的独立任务。字段全部落盘（xbed/tasks/&lt;matchId&gt;.json），
 * 客户端重启后按 uploadStatus 继续，不允许覆盖上一场。
 */
public class MatchTask {

    public enum UploadStatus {
        /** 已结束，等待 ReplayMod 切片产出回放。 */
        WAITING_REPLAY,
        /** 证据齐备，等待上传。 */
        READY,
        UPLOADING,
        /** 服务端已确认接收。 */
        SUBMITTED,
        /** 可重试的失败（网络/5xx/超时）。 */
        FAILED_RETRYABLE,
        /** 不可重试（校验失败/4xx/权限）。 */
        FAILED_FINAL,
        /** ReplayMod 没有产出任何 `_RM_` 标记结果。 */
        NO_OUTPUT,
        /** 设备被撤销 / 未授权。 */
        BLOCKED_AUTH
    }

    public enum CaptureQuality {
        /** 起止标记完整、日志范围完整。 */
        FULL,
        /** 起点或终点缺失、日志不完整、切片数量不足。 */
        PARTIAL,
        /** 无法确认任何有效范围。 */
        UNKNOWN
    }

    public String matchId;
    public String userId;
    public String gameId;
    public String serverKey;

    public long startedAt;
    public long endedAt;

    /** ReplayMod 录制时间轴（毫秒），-1 表示未写入。 */
    public int markerStart = -1;
    public int markerEnd = -1;

    public String replayPath;
    public String replaySha256;
    public String logPath;
    public String logSha256;
    /** complete | truncated，随 X-XBed-Log-Integrity 上报。 */
    public String logIntegrity = "";
    /** 录制过程异常（缺结束事件 / 断线 / 服务端判异常），随 X-XBed-Recording-Abnormal 上报。 */
    public boolean recordingAbnormal;

    public String uploadStatus = UploadStatus.WAITING_REPLAY.name();
    public String captureQuality = CaptureQuality.UNKNOWN.name();

    public int replayUploads;
    public int logUploads;
    public boolean replaySubmitted;
    public boolean logSubmitted;
    public long nextAttemptAt;
    public long updatedAt;
    public String note;

    public MatchTask() {
    }

    public MatchTask(String matchId) {
        this.matchId = matchId;
        this.startedAt = System.currentTimeMillis();
        this.updatedAt = this.startedAt;
    }

    public UploadStatus status() {
        try {
            return UploadStatus.valueOf(uploadStatus);
        } catch (Exception e) {
            return UploadStatus.WAITING_REPLAY;
        }
    }

    public void status(UploadStatus s) {
        this.uploadStatus = s.name();
        this.updatedAt = System.currentTimeMillis();
    }

    public CaptureQuality quality() {
        try {
            return CaptureQuality.valueOf(captureQuality);
        } catch (Exception e) {
            return CaptureQuality.UNKNOWN;
        }
    }

    public void quality(CaptureQuality q) {
        this.captureQuality = q.name();
        this.updatedAt = System.currentTimeMillis();
    }

    public boolean hasReplay() {
        return replayPath != null && !replayPath.isEmpty();
    }

    public boolean hasLog() {
        return logPath != null && !logPath.isEmpty();
    }

    @Override
    public String toString() {
        return "MatchTask{" + matchId + ", " + uploadStatus + ", " + captureQuality + "}";
    }
}
