package top.xuanjian.xbed;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.fml.common.FMLCommonHandler;
import top.xuanjian.xbed.lifecycle.MatchEvent;
import top.xuanjian.xbed.match.MatchManager;
import top.xuanjian.xbed.match.MatchTask;
import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Json;
import top.xuanjian.xbed.util.Logs;

import java.io.File;

/**
 * 无人值守验证模式（只在 CI/本地自测时启用）。
 *
 * <p>开启方式：JVM 参数 {@code -Dxbed.testmode=1}，可选
 * {@code -Dxbed.test.host=127.0.0.1}、{@code -Dxbed.test.port=25565}。
 * 流程：主菜单 → 连本地服务器 → 三段「比赛开始/结束」→ 断开 → 等切片 → 写报告 → 退出。</p>
 *
 * <p>它不改变生产逻辑：比赛事件在这里是**本地注入**的，等价于 EventPoller 投递；
 * 生产环境仍然只认 XBed 服务端事件。</p>
 */
public final class TestMode {

    private static final boolean ENABLED = "1".equals(System.getProperty("xbed.testmode"))
            || "1".equals(System.getenv("XBED_TESTMODE"));
    private static final String HOST = System.getProperty("xbed.test.host", "127.0.0.1");
    private static final int PORT = Integer.parseInt(System.getProperty("xbed.test.port", "25565"));
    private static final long WATCHDOG_MS = 9L * 60L * 1000L;

    private static int step = 0;
    private static long deadline;
    private static long startedAt;
    private static boolean finished;

    private TestMode() {
    }

    public static boolean enabled() {
        return ENABLED;
    }

    public static void tick(XBedRuntime runtime) {
        if (!ENABLED || finished) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (startedAt == 0L) {
            startedAt = now;
            deadline = now + 60_000L;
            Logs.info("[testmode] 启动，目标服务器 {}:{}", HOST, String.valueOf(PORT));
        }
        if (now - startedAt > WATCHDOG_MS) {
            report(runtime, "watchdog-timeout");
            finish(4);
            return;
        }

        switch (step) {
            case 0:
                if (mc.world == null && mc.currentScreen instanceof GuiMainMenu) {
                    Logs.info("[testmode] 连接服务器");
                    ServerData data = new ServerData("xbed-test", HOST + ":" + PORT, false);
                    mc.displayGuiScreen(new GuiConnecting(mc.currentScreen, mc, data));
                    deadline = now + 120_000L;
                    step = 1;
                }
                break;
            case 1:
                if (mc.world != null && mc.player != null) {
                    Logs.info("[testmode] 已进入世界，8s 后开始第一场");
                    deadline = now + 8_000L;
                    step = 2;
                } else if (now > deadline) {
                    report(runtime, "connect-timeout");
                    finish(2);
                }
                break;
            case 2:
                if (now >= deadline) {
                    fire(runtime, MatchEvent.Type.MATCH_START, "test-m1");
                    deadline = now + 10_000L;
                    step = 3;
                }
                break;
            case 3:
                if (now >= deadline) {
                    fire(runtime, MatchEvent.Type.MATCH_END, "test-m1");
                    deadline = now + 4_000L;
                    step = 4;
                }
                break;
            case 4:
                if (now >= deadline) {
                    fire(runtime, MatchEvent.Type.MATCH_START, "test-m2");
                    deadline = now + 10_000L;
                    step = 5;
                }
                break;
            case 5:
                if (now >= deadline) {
                    fire(runtime, MatchEvent.Type.MATCH_END, "test-m2");
                    deadline = now + 4_000L;
                    step = 6;
                }
                break;
            case 6:
                if (now >= deadline) {
                    fire(runtime, MatchEvent.Type.MATCH_START, "test-m3");
                    deadline = now + 8_000L;
                    step = 7;
                }
                break;
            case 7:
                if (now >= deadline) {
                    fire(runtime, MatchEvent.Type.MATCH_END, "test-m3");
                    deadline = now + 4_000L;
                    step = 8;
                }
                break;
            case 8:
                if (now >= deadline && mc.getConnection() != null) {
                    Logs.info("[testmode] 主动断开，触发 ReplayMod 后处理");
                    mc.getConnection().getNetworkManager().closeChannel(new TextComponentString("xbed test end"));
                    deadline = now + 240_000L;
                    step = 9;
                }
                break;
            case 9:
                if (allTasksFinal(runtime) || now > deadline) {
                    report(runtime, allTasksFinal(runtime) ? "ok" : "slice-timeout");
                    finish(allTasksFinal(runtime) ? 0 : 5);
                }
                break;
            default:
                break;
        }
    }

    private static boolean allTasksFinal(XBedRuntime runtime) {
        if (runtime == null || runtime.matches() == null) {
            return false;
        }
        MatchManager.UiState state = runtime.matches().state();
        if (state != MatchManager.UiState.DISCONNECTED && state != MatchManager.UiState.UPLOADING
                && state != MatchManager.UiState.ERROR) {
            return false;
        }
        for (MatchTask task : runtime.matches().allTasks()) {
            MatchTask.UploadStatus s = task.status();
            if (s == MatchTask.UploadStatus.WAITING_REPLAY) {
                return false;
            }
        }
        return true;
    }

    private static void fire(XBedRuntime runtime, MatchEvent.Type type, String matchId) {
        Logs.info("[testmode] 注入事件 {} {}", type, matchId);
        MatchEvent event = new MatchEvent(type, matchId, "game-" + matchId, "test-server",
                System.currentTimeMillis(), type.name(), "live", 1L, "testmode-" + matchId + "-" + type.name());
        final MatchEvent e = event;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null) {
            mc.addScheduledTask(() -> runtime.matches().onEvent(e));
        }
    }

    private static void report(XBedRuntime runtime, String result) {
        try {
            File dir = new File(Minecraft.getMinecraft().mcDataDir, "xbed/testmode");
            Io.ensureDir(dir);
            JsonObject root = new JsonObject();
            root.addProperty("result", result);
            root.addProperty("at", System.currentTimeMillis());
            JsonArray tasks = new JsonArray();
            int withReplay = 0;
            if (runtime != null && runtime.matches() != null) {
                for (MatchTask t : runtime.matches().allTasks()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("matchId", t.matchId);
                    o.addProperty("status", t.uploadStatus);
                    o.addProperty("quality", t.captureQuality);
                    o.addProperty("replayPath", t.replayPath);
                    o.addProperty("replaySha256", t.replaySha256);
                    o.addProperty("markerStart", t.markerStart);
                    o.addProperty("markerEnd", t.markerEnd);
                    o.addProperty("note", t.note);
                    if (t.hasReplay()) {
                        withReplay++;
                    }
                    tasks.add(o);
                }
            }
            root.addProperty("taskCount", tasks.size());
            root.addProperty("withReplay", withReplay);
            root.add("tasks", tasks);
            Io.writeAtomic(new File(dir, "report.json"), Json.PRETTY.toJson(root));
            Logs.info("[testmode] 报告已写入: result={} tasks={} withReplay={}", result,
                    String.valueOf(tasks.size()), String.valueOf(withReplay));
        } catch (Throwable t) {
            Logs.error("[testmode] 写报告失败", t);
        }
    }

    private static void finish(int code) {
        finished = true;
        try {
            Thread.sleep(500L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        FMLCommonHandler.instance().exitJava(code, false);
    }
}
