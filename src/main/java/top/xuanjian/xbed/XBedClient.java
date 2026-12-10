package top.xuanjian.xbed;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;

/**
 * XBed Client Mod —— 赛事证据自动采集客户端入口。
 *
 * <p>职责边界：本类只做 Mod 生命周期接线与组件装配，
 * 具体能力分布在 auth / api / lifecycle / match / replay / evidence / upload / storage / ui 各包中。</p>
 *
 * <p>线程约定：生命周期回调运行在 Minecraft 主线程，禁止在此做任何网络或文件 IO；
 * 后台任务必须投递到对应的工作线程（见 docs/ARCHITECTURE.md）。</p>
 */
@Mod(
        modid = XBedClient.MODID,
        name = XBedClient.NAME,
        version = XBedClient.VERSION,
        acceptedMinecraftVersions = "[1.12.2]",
        clientSideOnly = true,
        guiFactory = "top.xuanjian.xbed.ui.XBedGuiFactory"
)
public final class XBedClient {

    public static final String MODID = "xbedclient";
    public static final String NAME = "XBed Client Mod";
    /** 与 gradle.properties 中 mod_version 保持一致。 */
    public static final String VERSION = "0.1.0-SNAPSHOT";

    private static final Logger LOGGER = LogManager.getLogger(NAME);

    private static XBedRuntime runtime;
    private static KeyBinding openConfigKey;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        LOGGER.info("{} {} 初始化：gameDir={}", NAME, VERSION, event.getModConfigurationDirectory().getParentFile());
        LOGGER.info("技术基线：Minecraft 1.12.2 / Java 8；ReplayMod 由适配层在运行期探测，不随本 Mod 分发。");
        try {
            runtime = XBedRuntime.create(event.getModConfigurationDirectory().getParentFile());
        } catch (Throwable t) {
            LOGGER.error("XBed 运行期装配失败，客户端将以「未启用」状态继续", t);
        }
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
        openConfigKey = new KeyBinding("key.xbed.config", KeyConflictContext.IN_GAME, Keyboard.KEY_K, "key.categories.xbed");
        ClientRegistry.registerKeyBinding(openConfigKey);
        // 客户端指令：/xbedclient 直接打开设置界面（Mod 列表的 Config 按钮同样可用）
        ClientCommandHandler.instance.registerCommand(new CommandBase() {
            @Override
            public String getName() {
                return "xbedclient";
            }

            @Override
            public String getUsage(ICommandSender sender) {
                return "/xbedclient";
            }

            @Override
            public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
                if (runtime == null) {
                    return;
                }
                Minecraft.getMinecraft().addScheduledTask(runtime::openConfigGui);
            }

            @Override
            public int getRequiredPermissionLevel() {
                return 0;
            }
        });
        LOGGER.info("{} 加载完成：默认自动录制 + 赛事标记 + 自动上传（日志采集需显式授权）", NAME);
        LOGGER.info("设置界面入口：Mod 列表的 Config 按钮、指令 /xbedclient、按键 K");
    }

    // ------------------------------------------------------------------ Forge 事件

    @SubscribeEvent
    public void onClientConnected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        if (runtime != null) {
            runtime.onConnected();
        }
    }

    @SubscribeEvent
    public void onClientDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        if (runtime != null) {
            runtime.onDisconnected();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || runtime == null) {
            return;
        }
        runtime.tick();
        if (openConfigKey != null && openConfigKey.isPressed()) {
            runtime.openConfigGui();
        }
        TestMode.tick(runtime);
    }

    @SubscribeEvent
    public void onRenderOverlay(RenderGameOverlayEvent.Post event) {
        if (runtime != null && runtime.hud() != null) {
            runtime.hud().render(event);
        }
    }

    /** 供测试模式与调试读取。 */
    public static XBedRuntime runtime() {
        return runtime;
    }

    public static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    public static Logger logger() {
        return LOGGER;
    }
}
