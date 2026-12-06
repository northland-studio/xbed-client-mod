package top.xuanjian.xbed.replay;

/**
 * ReplayMod 适配层的唯一出口。
 *
 * <p>项目中**只有本包**允许接触 ReplayMod：其它包一律通过该接口，
 * 这样在 ReplayMod 缺失或版本不匹配时，日志采集/上传等能力仍可用，
 * 且状态可以如实上报给界面。</p>
 */
public interface ReplayAdapter {

    /** 兼容性探测结果。 */
    class Probe {
        public final boolean installed;
        public final String version;
        public final boolean apiComplete;
        public final String detail;

        public Probe(boolean installed, String version, boolean apiComplete, String detail) {
            this.installed = installed;
            this.version = version;
            this.apiComplete = apiComplete;
            this.detail = detail;
        }

        public boolean usable() {
            return installed && apiComplete;
        }
    }

    Probe probe();

    /** 是否处于录制中（ReplayMod 已注入 PacketListener）。 */
    boolean isRecording();

    /** 当前录制时间轴（毫秒），无录制时返回 -1。 */
    int currentDuration();

    boolean addMarker(String name);

    boolean addMarker(String name, int timeMs);

    /** RecordingMod 的录制目录（replay_recordings/recording）。 */
    java.io.File recordingFolder();

    /** 原始整段文件目录（replay_recordings/raw）。 */
    java.io.File rawFolder();
}
