package top.xuanjian.xbed;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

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
        clientSideOnly = true
)
public final class XBedClient {

    public static final String MODID = "xbedclient";
    public static final String NAME = "XBed Client Mod";
    /** 与 gradle.properties 中 mod_version 保持一致。 */
    public static final String VERSION = "0.1.0-SNAPSHOT";

    private static final Logger LOGGER = LogManager.getLogger(NAME);

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        LOGGER.info("{} {} 初始化：gameDir={}", NAME, VERSION, event.getModConfigurationDirectory().getParentFile());
        LOGGER.info("技术基线：Minecraft 1.12.2 / Java 8；ReplayMod 由适配层在运行期探测，不随本 Mod 分发。");
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        // TODO(ui): 注册配置界面与 HUD
        // TODO(lifecycle): 启动赛事事件轮询（后台线程，需先完成授权）
        LOGGER.info("{} 加载完成（证据采集功能尚未实现，处于 P0 骨架阶段）", NAME);
    }

    public static Logger logger() {
        return LOGGER;
    }
}
