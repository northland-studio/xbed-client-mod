package top.xuanjian.xbed.replay;

/** ReplayMod 的三个切片标记名（已按 2.6.24 字节码核对，见 docs/REPLAYMOD-COMPAT.md）。 */
public final class ReplayMarkers {

    public static final String START_CUT = "_RM_START_CUT";
    public static final String END_CUT = "_RM_END_CUT";
    public static final String SPLIT = "_RM_SPLIT";

    private ReplayMarkers() {
    }
}
