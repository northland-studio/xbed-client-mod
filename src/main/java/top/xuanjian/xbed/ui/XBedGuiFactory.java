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
        return new GuiXBedConfig(parentScreen, runtime);
    }

    @Override
    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return null;
    }
}
