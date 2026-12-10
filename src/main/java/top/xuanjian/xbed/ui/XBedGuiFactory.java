package top.xuanjian.xbed.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.client.IModGuiFactory;
import top.xuanjian.xbed.XBedRuntime;

import java.util.Set;

/** Forge 的 mod 列表「Config」按钮入口。 */
public class XBedGuiFactory implements IModGuiFactory {

    @Override
    public void initialize(Minecraft minecraftInstance) {
        // 无需初始化
    }

    @Override
    public boolean hasConfigGui() {
        return true;
    }

    @Override
    public GuiScreen createConfigGui(GuiScreen parentScreen) {
        XBedRuntime runtime = XBedRuntime.get();
        if (runtime == null) {
            // 运行期装配失败（preInit 抛异常）时不要让 Mod 列表的 Config 按钮直接崩掉
            return new GuiScreen() {
                @Override
                public void drawScreen(int mouseX, int mouseY, float partialTicks) {
                    drawDefaultBackground();
                    drawCenteredString(fontRenderer, "XBed 运行期未初始化，请查看游戏日志",
                            width / 2, height / 2, 0xFFFFFF);
                    super.drawScreen(mouseX, mouseY, partialTicks);
                }
            };
        }
        return new GuiXBedConfig(parentScreen, runtime);
    }

    @Override
    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return null;
    }
}
