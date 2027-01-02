package net.minecraft.launchwrapper;

import java.util.HashMap;
import java.util.Map;

/**
 * Minimal LaunchWrapper compatibility shim for legacy Forge mods (e.g. GeckoLib 3, Fapcraft) that read
 * {@code Launch.blackboard} to detect a deobfuscated development environment. Fabric runs production-like
 * intermediary names, so report {@code fml.deobfuscatedEnvironment = false}.
 */
public final class Launch {
    public static final Map<String, Object> blackboard = new HashMap<>();

    static {
        blackboard.put("fml.deobfuscatedEnvironment", Boolean.FALSE);
        blackboard.put("fml.isDevEnvironment", Boolean.FALSE);
    }

    private Launch() {}
}
