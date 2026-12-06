package top.xuanjian.xbed.replay;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.ModContainer;
import top.xuanjian.xbed.util.Logs;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * 基于**受控反射**的 ReplayMod 适配器（不编译期依赖、不打包、不修改 ReplayMod）。
 *
 * <p>反射目标与原因、脆弱性、降级方案记录在 docs/REPLAYMOD-COMPAT.md §7.1。
 * 所有异常都在这里被吸收并返回 false/空值，绝不让 ReplayMod 的版本差异炸穿主线程。</p>
 */
public class ReplayModAdapter implements ReplayAdapter {

    private static final String MOD_ID = "replaymod";

    private Class<?> recordingClass;
    private Class<?> connectionHandlerClass;
    private Class<?> packetListenerClass;
    private Class<?> replayModClass;
    private Class<?> foldersClass;

    private Field instanceField;
    private Method getConnectionEventHandler;
    private Method getPacketListener;
    private Method addMarker1;
    private Method addMarker2;
    private Method getCurrentDuration;

    private Field foldersField;
    private Method getRecordingFolder;
    private Method getRawReplayFolder;

    private volatile Probe probe;
    private volatile boolean resolved;

    @Override
    public Probe probe() {
        Probe p = probe;
        if (p != null) {
            return p;
        }
        synchronized (this) {
            if (probe == null) {
                probe = buildProbe();
            }
            return probe;
        }
    }

    private Probe buildProbe() {
        String version = "unknown";
        boolean installed = false;
        try {
            installed = Loader.isModLoaded(MOD_ID);
            if (installed) {
                ModContainer container = Loader.instance().getIndexedModList().get(MOD_ID);
                if (container != null && container.getVersion() != null) {
                    version = container.getVersion();
                }
            }
        } catch (Throwable t) {
            Logs.warn("读取 ReplayMod 版本失败: {}", t.toString());
        }

        if (!installed) {
            return new Probe(false, "-", false, "未安装 ReplayMod");
        }

        resolve();
        if (!resolved) {
            return new Probe(true, version, false, "ReplayMod 已安装但适配反射目标缺失（版本不兼容）");
        }
        return new Probe(true, version, true, "反射目标就绪");
    }

    private synchronized void resolve() {
        if (resolved) {
            return;
        }
        try {
            recordingClass = Class.forName("com.replaymod.recording.ReplayModRecording");
            connectionHandlerClass = Class.forName("com.replaymod.recording.handler.ConnectionEventHandler");
            packetListenerClass = Class.forName("com.replaymod.recording.packet.PacketListener");

            instanceField = recordingClass.getField("instance");
            getConnectionEventHandler = recordingClass.getMethod("getConnectionEventHandler");
            getPacketListener = connectionHandlerClass.getMethod("getPacketListener");
            addMarker1 = packetListenerClass.getMethod("addMarker", String.class);
            addMarker2 = packetListenerClass.getMethod("addMarker", String.class, int.class);
            getCurrentDuration = packetListenerClass.getMethod("getCurrentDuration");

            try {
                replayModClass = Class.forName("com.replaymod.core.ReplayMod");
                foldersClass = Class.forName("com.replaymod.core.files.ReplayFoldersService");
                foldersField = replayModClass.getField("folders");
                getRecordingFolder = foldersClass.getMethod("getRecordingFolder");
                getRawReplayFolder = foldersClass.getMethod("getRawReplayFolder");
            } catch (Throwable t) {
                Logs.warn("ReplayMod 目录 API 不可用，将使用默认路径: {}", t.toString());
            }

            resolved = true;
            Logs.info("ReplayMod 适配层已就绪（{}）", probeVersionString());
        } catch (Throwable t) {
            resolved = false;
            Logs.error("ReplayMod 适配层解析失败（版本不兼容？）", t);
        }
    }

    private String probeVersionString() {
        try {
            ModContainer c = Loader.instance().getIndexedModList().get(MOD_ID);
            return c == null ? "?" : c.getVersion();
        } catch (Throwable t) {
            return "?";
        }
    }

    private Object packetListener() {
        if (!probe().usable()) {
            return null;
        }
        resolve();
        try {
            Object recording = instanceField.get(null);
            if (recording == null) {
                return null;
            }
            Object handler = getConnectionEventHandler.invoke(recording);
            if (handler == null) {
                return null;
            }
            return getPacketListener.invoke(handler);
        } catch (InvocationTargetException e) {
            Logs.error("调用 ReplayMod 失败（packetListener）", e.getCause() == null ? e : e.getCause());
        } catch (Throwable t) {
            Logs.error("调用 ReplayMod 失败（packetListener）", t);
        }
        return null;
    }

    @Override
    public boolean isRecording() {
        return packetListener() != null;
    }

    @Override
    public int currentDuration() {
        Object listener = packetListener();
        if (listener == null) {
            return -1;
        }
        try {
            Object v = getCurrentDuration.invoke(listener);
            return v instanceof Long ? (int) ((Long) v).longValue() : -1;
        } catch (Throwable t) {
            Logs.error("读取录制时长失败", t);
            return -1;
        }
    }

    @Override
    public boolean addMarker(String name) {
        Object listener = packetListener();
        if (listener == null) {
            return false;
        }
        try {
            addMarker1.invoke(listener, name);
            return true;
        } catch (Throwable t) {
            Logs.error("写入标记失败: " + name, t);
            return false;
        }
    }

    @Override
    public boolean addMarker(String name, int timeMs) {
        Object listener = packetListener();
        if (listener == null) {
            return false;
        }
        try {
            addMarker2.invoke(listener, name, timeMs);
            return true;
        } catch (Throwable t) {
            Logs.error("写入标记失败: " + name + "@" + timeMs, t);
            return false;
        }
    }

    @Override
    public File recordingFolder() {
        File f = invokeFolder(getRecordingFolder);
        return f != null ? f : new File(baseDir(), "replay_recordings/recording");
    }

    @Override
    public File rawFolder() {
        File f = invokeFolder(getRawReplayFolder);
        return f != null ? f : new File(baseDir(), "replay_recordings/raw");
    }

    private File invokeFolder(Method m) {
        if (m == null || foldersField == null) {
            return null;
        }
        try {
            Object mod = replayModClass.getField("instance").get(null);
            if (mod == null) {
                return null;
            }
            Object folders = foldersField.get(mod);
            if (folders == null) {
                return null;
            }
            Object path = m.invoke(folders);
            if (path instanceof java.nio.file.Path) {
                return ((java.nio.file.Path) path).toFile();
            }
        } catch (Throwable t) {
            Logs.warn("获取 ReplayMod 目录失败，使用默认值: {}", t.toString());
        }
        return null;
    }

    private static File baseDir() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.mcDataDir != null) {
                return mc.mcDataDir;
            }
        } catch (Throwable ignored) {
            // 非客户端环境
        }
        return new File(".");
    }
}
