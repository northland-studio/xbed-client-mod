package top.xuanjian.xbed.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import top.xuanjian.xbed.auth.AuthManager;
import top.xuanjian.xbed.config.ClientConfig;
import top.xuanjian.xbed.match.MatchManager;
import top.xuanjian.xbed.upload.UploadQueue;

/**
 * 常驻 HUD：授权状态 + 录制状态 + 上传队列。可用配置关闭。
 * 只在主线程渲染，不读磁盘、不发网络请求。
 */
public class HudRenderer {

    private final ClientConfig config;
    private final MatchManager matches;
    private final UploadQueue uploads;
    private final AuthManager auth;

    public HudRenderer(ClientConfig config, MatchManager matches, UploadQueue uploads, AuthManager auth) {
        this.config = config;
        this.matches = matches;
        this.uploads = uploads;
        this.auth = auth;
    }

    public void render(RenderGameOverlayEvent.Post event) {
        if (!config.ui.hud || event.getType() != RenderGameOverlayEvent.ElementType.HOTBAR) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.fontRenderer == null || mc.gameSettings.hideGUI) {
            return;
        }

        String[] lines = new String[]{
                "XBed · " + auth.state().name(),
                matches.statusLine(),
                "上传: " + uploads.lastResult()
        };

        int width = 0;
        for (String line : lines) {
            width = Math.max(width, mc.fontRenderer.getStringWidth(line));
        }
        int x = Math.max(2, config.ui.hudX);
        int y = Math.max(2, config.ui.hudY);
        int pad = 3;
        Gui.drawRect(x - pad, y - pad, x + width + pad, y + lines.length * 10 + pad, 0x90000000);
        for (int i = 0; i < lines.length; i++) {
            mc.fontRenderer.drawStringWithShadow(lines[i], x, y + i * 10, i == 0 ? 0x55FFFF : 0xFFFFFF);
        }
    }
}
