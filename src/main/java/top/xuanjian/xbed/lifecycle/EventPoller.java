package top.xuanjian.xbed.lifecycle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import top.xuanjian.xbed.api.ApiException;
import top.xuanjian.xbed.api.XBedApi;
import top.xuanjian.xbed.auth.AuthManager;
import top.xuanjian.xbed.util.Json;
import top.xuanjian.xbed.util.Logs;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 赛事事件轮询器（后台线程）。
 *
 * <p>只有在「已授权 + 正在服务器会话中」才轮询；网络失败按指数退避重试，
 * 令牌失效则暂停并等待重新授权。cursor 成功后立即落盘。</p>
 */
public class EventPoller {

    public interface Listener {
        void onEvent(MatchEvent event);
    }

    private final XBedApi api;
    private final AuthManager auth;
    private final CursorStore cursorStore;
    private final Listener listener;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread thread;

    private static final int PAGE_LIMIT = 50;
    /** hasMore 连续翻页上限，避免服务端游标不前进时死循环。 */
    private static final int MAX_PAGES_PER_ROUND = 20;

    private volatile boolean inSession;
    private volatile long pollIntervalMs = 5000L;
    private volatile long backoffMs = 0L;
    private volatile String lastError;

    public EventPoller(XBedApi api, AuthManager auth, CursorStore cursorStore, Listener listener) {
        this.api = api;
        this.auth = auth;
        this.cursorStore = cursorStore;
        this.listener = listener;
    }

    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        thread = new Thread(this::loop, "xbed-events");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running.set(false);
        if (thread != null) {
            thread.interrupt();
        }
    }

    public void setInSession(boolean value) {
        this.inSession = value;
        if (value) {
            this.backoffMs = 0L;
        }
    }

    public String lastError() {
        return lastError;
    }

    private void loop() {
        while (running.get()) {
            try {
                if (!inSession) {
                    Thread.sleep(500L);
                    continue;
                }
                if (auth.state() != AuthManager.State.AUTHORIZED) {
                    Thread.sleep(2000L);
                    continue;
                }
                pollOnce();
                Thread.sleep(backoffMs > 0 ? backoffMs : pollIntervalMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                Logs.error("事件轮询异常", t);
                lastError = t.toString();
                sleepQuietly(5000L);
            }
        }
    }

    private void pollOnce() {
        String cursor = cursorStore.get();
        try {
            // hasMore 时立刻再拉一页，不等下一个轮询周期
            for (int page = 0; page < MAX_PAGES_PER_ROUND; page++) {
                JsonObject resp = api.fetchEvents(cursor, PAGE_LIMIT);
                JsonArray events = resp.has("events") ? resp.getAsJsonArray("events") : new JsonArray();
                List<MatchEvent> parsed = new ArrayList<MatchEvent>();
                String username = localUsername();
                for (JsonElement e : events) {
                    if (e != null && e.isJsonObject()) {
                        parsed.add(MatchEvent.parse(e.getAsJsonObject(), username));
                    }
                }
                for (MatchEvent event : parsed) {
                    try {
                        listener.onEvent(event);
                    } catch (RuntimeException ex) {
                        Logs.error("处理赛事事件失败: " + event, ex);
                    }
                }
                String next = resp.has("cursor") && !resp.get("cursor").isJsonNull()
                        ? resp.get("cursor").getAsString() : cursor;
                boolean hasMore = Json.bool(resp, "hasMore", false);
                if (next != null) {
                    cursorStore.set(next);
                }
                if (!hasMore || next == null || next.equals(cursor)) {
                    break;
                }
                cursor = next;
            }
            backoffMs = 0L;
            lastError = null;
        } catch (ApiException e) {
            if (e.authFailure) {
                lastError = "授权失效：" + e.getMessage();
                Logs.warn("事件轮询被拒绝（{}），暂停等待重新授权", e.getMessage());
                sleepQuietly(15000L);
                return;
            }
            backoffMs = backoffMs <= 0 ? 2000L : Math.min(backoffMs * 2, 60000L);
            lastError = e.getMessage();
            Logs.warn("事件轮询失败（{}），{} ms 后重试", e.getMessage(), String.valueOf(backoffMs));
        }
    }

    private static String localUsername() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            return mc == null || mc.getSession() == null ? null : mc.getSession().getUsername();
        } catch (Throwable ignored) {
            // 非客户端环境（单元测试）
            return null;
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
