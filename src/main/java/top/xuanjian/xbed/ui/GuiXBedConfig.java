package top.xuanjian.xbed.ui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import top.xuanjian.xbed.auth.AuthManager;
import top.xuanjian.xbed.config.ClientConfig;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 客户端设置界面：授权 / 自动上传 / HUD / 日志采集（显式同意）。
 * 不提供「手动输入 Token」入口——授权只能走玄剑 OAuth。
 *
 * <p>授权链接由界面展示并由用户点击打开（后台线程自动拉浏览器在部分环境下不可用）。</p>
 */
public class GuiXBedConfig extends GuiScreen {

    /** 由 XBedRuntime 实现，避免 UI 直接依赖装配层。 */
    public interface Host {
        ClientConfig config();

        AuthManager auth();

        void saveConfig();

        void login();

        void logout();

        /** 打开当前待确认的授权页面；没有待确认链接时返回 false。 */
        boolean openAuthUrl();

        String statusText();
    }

    private static final int BTN_AUTO_UPLOAD = 0;
    private static final int BTN_HUD = 1;
    private static final int BTN_LOG = 2;
    private static final int BTN_AUTH = 3;
    private static final int BTN_DONE = 4;
    private static final int BTN_OPEN_AUTH = 5;

    private final GuiScreen parent;
    private final Host host;
    private final List<String> extraLines = new ArrayList<String>();
    private String lastPendingUrl;

    public GuiXBedConfig(GuiScreen parent, Host host) {
        this.parent = parent;
        this.host = host;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int cx = width / 2 - 100;
        int y = height / 2 - 40;

        ClientConfig cfg = host.config();
        buttonList.add(new GuiButton(BTN_AUTO_UPLOAD, cx, y, 200, 20,
                "自动上传: " + onOff(cfg.capture.autoUpload)));
        buttonList.add(new GuiButton(BTN_HUD, cx, y + 24, 200, 20,
                "状态 HUD: " + onOff(cfg.ui.hud)));
        buttonList.add(new GuiButton(BTN_LOG, cx, y + 48, 200, 20,
                "日志采集: " + onOff(cfg.capture.logCapture) + (cfg.capture.logCapture ? "" : "（需授权）")));
        buttonList.add(new GuiButton(BTN_AUTH, cx, y + 72, 200, 20,
                host.auth().state() == AuthManager.State.AUTHORIZED ? "退出玄剑账号" : "登录玄剑账号"));
        if (host.auth().pendingAuthUrl() != null) {
            buttonList.add(new GuiButton(BTN_OPEN_AUTH, cx, y + 96, 200, 20, "打开授权页面"));
        }
        buttonList.add(new GuiButton(BTN_DONE, cx + 50, y + 122, 100, 20, "完成"));
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        // 授权链接是后台线程拿到的：出现/消失时重建按钮
        String url = host.auth().pendingAuthUrl();
        if (url == null ? lastPendingUrl != null : !url.equals(lastPendingUrl)) {
            lastPendingUrl = url;
            initGui();
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        ClientConfig cfg = host.config();
        switch (button.id) {
            case BTN_AUTO_UPLOAD:
                cfg.capture.autoUpload = !cfg.capture.autoUpload;
                break;
            case BTN_HUD:
                cfg.ui.hud = !cfg.ui.hud;
                break;
            case BTN_LOG:
                cfg.capture.logCapture = !cfg.capture.logCapture;
                if (cfg.capture.logCapture) {
                    // 点击即视为显式授权，落盘时间戳便于事后审计
                    cfg.capture.logConsentAccepted = true;
                    cfg.capture.logConsentAcceptedAt = System.currentTimeMillis();
                }
                break;
            case BTN_AUTH:
                if (host.auth().state() == AuthManager.State.AUTHORIZED) {
                    host.logout();
                } else {
                    host.login();
                    extraLines.clear();
                    extraLines.add("正在获取授权链接，拿到后点击「打开授权页面」。");
                }
                break;
            case BTN_OPEN_AUTH:
                if (!host.openAuthUrl()) {
                    extraLines.clear();
                    extraLines.add("授权链接已失效，请重新点击「登录玄剑账号」。");
                }
                break;
            case BTN_DONE:
                host.saveConfig();
                mc.displayGuiScreen(parent);
                return;
            default:
                break;
        }
        host.saveConfig();
        initGui();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRenderer, "XBed 赛事辅助客户端", width / 2, height / 2 - 70, 0xFFFFFF);
        drawCenteredString(fontRenderer, host.statusText(), width / 2, height / 2 - 56, 0xA0A0A0);

        int y = height / 2 + 96;
        String pending = host.auth().pendingAuthUrl();
        if (pending != null) {
            drawCenteredString(fontRenderer, "授权链接（可手动复制到浏览器）：", width / 2, y, 0x55FFFF);
            y += 12;
            for (String chunk : wrap(pending, 70)) {
                drawCenteredString(fontRenderer, chunk, width / 2, y, 0xFFFFFF);
                y += 10;
            }
        }
        for (String line : extraLines) {
            drawCenteredString(fontRenderer, line, width / 2, y, 0xFFFF55);
            y += 12;
        }
        drawCenteredString(fontRenderer,
                "日志采集默认关闭；开启后仅上传本场比赛窗口内的日志片段，可随时关闭。",
                width / 2, height - 40, 0x808080);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < text.length(); i += width) {
            out.add(text.substring(i, Math.min(text.length(), i + width)));
        }
        return out;
    }

    private static String onOff(boolean value) {
        return value ? "开" : "关";
    }
}
