package top.xuanjian.xbed.util;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** 诊断日志：所有异常都必须留下可追踪痕迹，禁止静默吞掉。 */
public final class Logs {

    private static final Logger FILE = LogManager.getLogger("XBedClient");

    private Logs() {
    }

    public static void info(String msg, Object... args) {
        FILE.info(msg, args);
    }

    public static void warn(String msg, Object... args) {
        FILE.warn(msg, args);
    }

    public static void error(String msg, Throwable t) {
        FILE.error(msg, t);
    }

    public static Logger logger() {
        return FILE;
    }
}
