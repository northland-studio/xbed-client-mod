package top.xuanjian.xbed.match;

/** 把工作投递到 Minecraft 主线程（ReplayMod 的 addMarker 会读取相机实体，必须在主线程调用）。 */
public interface Scheduler {
    void runOnMainThread(Runnable task);
}
