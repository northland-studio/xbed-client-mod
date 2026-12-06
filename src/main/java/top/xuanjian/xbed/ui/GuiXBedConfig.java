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
 */
public class GuiXBedConfig extends GuiScreen {

    /** 由 XBedRuntime 实现，避免 UI 直接依赖装配层。 */
    public interface Host {
        ClientConfig config();

        AuthManager auth();

        void saveConfig();

        void login();

        void logout();

        String statusText();
    }

    private final GuiScreen parent;
    private final Host host;
    private final List<String> extraLines = new ArrayList<String>();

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
        buttonList.add(new GuiButton(0, cx, y, 200, 20,
                "自动上传: " + onOff(cfg.capture.autoUpload)));
        buttonList.add(new GuiButton(1, cx, y + 24, 200, 20,
                "状态 HUD: " + onOff(cfg.ui.hud)));
        buttonList.add(new GuiButton(2, cx, y + 48, 200, 20,
                "日志采集: " + onOff(cfg.capture.logCapture) + (cfg.capture.logCapture ? "" : "（需授权）")));
        buttonList.add(new GuiButton(3, cx, y + 72, 200, 20,
                host.auth().state() == AuthManager.State.AUTHORIZED ? "退出玄剑账号" : "登录玄剑账号"));
        buttonList.add(new GuiButton(4, cx + 50, y + 104, 100, 20, "完成"));
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        ClientConfig cfg = host.config();
        switch (button.id) {
            case 0:
                cfg.capture.autoUpload = !cfg.capture.autoUpload;
                break;
            case 1:
                cfg.ui.hud = !cfg.ui.hud;
                break;
            case 2:
                cfg.capture.logCapture = !cfg.capture.logCapture;
                if (cfg.capture.logCapture) {
                    // 点击即视为显式授权，落盘时间戳便于事后审计
                    cfg.capture.logConsentAccepted = true;
                    cfg.capture.logConsentAcceptedAt = System.currentTimeMillis();
                }
                break;
            case 3:
                if (host.auth().state() == AuthManager.State.AUTHORIZED) {
                    host.logout();
                } else {
                    host.login();
                    extraLines.clear();
                    extraLines.add("已打开浏览器，请在浏览器中完成玄剑授权。");
                }
                break;
            case 4:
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

        int y = height / 2 + 72;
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

    private static String onOff(boolean value) {
        return value ? "开" : "关";
    }
}
