package net.minecraftforge.fml.common;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Forge 1.12.2 {@code FMLLog} shim. Real 1.12.2 mods log through it in every lifecycle handler
 * ({@code FMLLog.info("...", args)}); the shim writes to a log4j2 logger named {@code ForgeMod}, the
 * same logger name Forge uses. log4j-api is supplied by Minecraft at run time (compile-only dependency
 * for this jar).
 */
public final class FMLLog {
    /** The logger Forge 1.12.2 exposes ({@code FMLLog.log}); kept non-final so older code can reassign it. */
    public static Logger log = LogManager.getLogger("ForgeMod");

    private FMLLog() {}

    public static void info(String format, Object... data) {
        log.log(Level.INFO, format(format, data));
    }

    public static void warning(String format, Object... data) {
        log.log(Level.WARN, format(format, data));
    }

    public static void severe(String format, Object... data) {
        log.log(Level.ERROR, format(format, data));
    }

    public static void bigWarning(String format, Object... data) {
        log.log(Level.WARN, format(format, data));
    }

    public static void log(Level level, String format, Object... data) {
        FMLLog.log.log(level, format(format, data));
    }

    public static void log(Level level, Throwable throwable, String format, Object... data) {
        FMLLog.log.log(level, format(format, data), throwable);
    }

    /** Forge formats with {@link String#format} when arguments are passed; a plain message is used verbatim. */
    private static String format(String format, Object... data) {
        if (format == null) return "null";
        if (data == null || data.length == 0) return format;
        try {
            return String.format(format, data);
        } catch (RuntimeException e) {
            return format;
        }
    }
}