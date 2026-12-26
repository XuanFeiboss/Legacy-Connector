package org.kylebeep.legacyconnector.fabric;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Fabric {@code main} entrypoint: logs what the translation pipeline served at preLaunch, starts the
 * {@code @Mod} classes of the served legacy jars through the minimal Forge lifecycle (preInit > init >
 * postInit), then runs the optional self-test probes of the served legacy jars (resource
 * {@code META-INF/legacyconnector/probe.txt} in the legacy jar: one
 * {@code fully.qualified.ClassName#staticNoArgMethod} per line; the method's return value is printed).
 */
public final class FabricMod implements ModInitializer {
    @Override
    public void onInitialize() {
        List<FabricLegacyMods.Served> served = FabricLegacyMods.served();
        FabricLegacyMods.log("game init: " + served.size() + " legacy mod(s) served by the translation layer");
        int started = FabricForgeLifecycle.run(FabricLoader.getInstance().getGameDir(), served);
        FabricLegacyMods.log("forge lifecycle: " + started + " mod(s) started");
        // The server-stopping handlers collected at start run when the host JVM shuts down (server stop).
        Runtime.getRuntime().addShutdownHook(new Thread(FabricForgeLifecycle::fireServerStopping, "legacyconnector-forge-stopping"));
        for (FabricLegacyMods.Served item : served) runProbes(item);
    }

    private static void runProbes(FabricLegacyMods.Served served) {
        try (ZipFile zip = new ZipFile(served.remappedJar().toFile())) {
            ZipEntry entry = zip.getEntry(FabricLegacyMods.PROBE_RESOURCE);
            if (entry == null) return;
            String text;
            try (InputStream in = zip.getInputStream(entry)) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            for (String line : text.split("\\R")) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int hash = line.indexOf('#');
                if (hash <= 0) continue;
                String className = line.substring(0, hash);
                String methodName = line.substring(hash + 1);
                try {
                    Class<?> type = Class.forName(className);
                    Object result = type.getMethod(methodName).invoke(null);
                    FabricLegacyMods.log("probe " + line + " -> " + result);
                } catch (Throwable t) {
                    Throwable cause = t;
                    while (cause.getClass().getName().equals("java.lang.reflect.InvocationTargetException") && cause.getCause() != null) {
                        cause = cause.getCause();
                    }
                    FabricLegacyMods.log("probe " + line + " FAILED: " + cause);
                }
            }
        } catch (Throwable t) {
            FabricLegacyMods.log("probe read failed for " + served.mod().modId() + ": " + t);
        }
    }
}