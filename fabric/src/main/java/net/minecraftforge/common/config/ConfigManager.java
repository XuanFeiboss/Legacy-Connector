package net.minecraftforge.common.config;

/**
 * Forge 1.12.2 {@code ConfigManager} shim: annotation-config sync entry point
 * ({@code ConfigManager.sync(modid, Config.Type.INSTANCE)} called from a {@code ConfigChangedEvent}
 * handler) is a logged no-op — the {@code @Config} holders stay at their Java defaults.
 */
public final class ConfigManager {
    private ConfigManager() {}

    public static void sync(String modId, Config.Type type) {
        System.out.println("[legacyconnector-fabric] ConfigManager.sync(" + modId + ", " + type + "): annotation configs keep their defaults");
    }

    public static void sync(String modId, String category, Config.Type type) {
        sync(modId, type);
    }
}
