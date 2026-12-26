package net.minecraftforge.fml.client.event;

import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code ConfigChangedEvent} shim (type only): mods annotate handlers
 * {@code @SubscribeEvent public static void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event)}
 * and ask {@code event.getModID()}. The host does not post config-change events.
 */
public class ConfigChangedEvent extends Event {
    private final String modID;
    private final boolean isWorldRunning;
    private final boolean requiresMcRestart;
    private final String configID;

    public ConfigChangedEvent(String modID, String configID, boolean isWorldRunning, boolean requiresMcRestart) {
        this.modID = modID;
        this.configID = configID;
        this.isWorldRunning = isWorldRunning;
        this.requiresMcRestart = requiresMcRestart;
    }

    public String getModID() {
        return modID;
    }

    public String getConfigID() {
        return configID;
    }

    public boolean isWorldRunning() {
        return isWorldRunning;
    }

    public boolean requiresMcRestart() {
        return requiresMcRestart;
    }

    public static class OnConfigChangedEvent extends ConfigChangedEvent {
        public OnConfigChangedEvent(String modID, boolean isWorldRunning, boolean requiresMcRestart, String configID) {
            super(modID, configID, isWorldRunning, requiresMcRestart);
        }
    }
}
