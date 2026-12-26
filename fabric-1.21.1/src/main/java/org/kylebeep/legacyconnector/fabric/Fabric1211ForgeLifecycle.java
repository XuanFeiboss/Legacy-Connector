package org.kylebeep.legacyconnector.fabric;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.ModMetadata;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

/**
 * Minimal Forge 1.12.2 lifecycle on the Fabric host: after the legacy jars were remapped and put on the
 * Knot classpath, finds the {@code @Mod} classes in them, builds a mod instance and calls their
 * {@code @Mod.EventHandler} methods in Forge order (preInit, init, postInit) with the shim event objects.
 *
 * <p>What this slice does: {@code @Mod} annotation, no-arg construction, lifecycle handler dispatch.
 * Not yet: registries, the Forge event bus, networking, sided proxies, dependency sorting.</p>
 */
public final class Fabric1211ForgeLifecycle {
    private static final List<String> STARTED = new ArrayList<>();

    private Fabric1211ForgeLifecycle() {}

    /** Mod ids whose {@code @Mod} class was constructed and taken through the three lifecycle stages. */
    public static synchronized List<String> started() {
        return List.copyOf(STARTED);
    }

    /** Finds and starts every {@code @Mod} class of the served legacy jars. Returns the number of mods started. */
    public static synchronized int run(Path gameDir, List<Fabric1211LegacyMods.Served> served) {
        STARTED.clear();
        int started = 0;
        for (Fabric1211LegacyMods.Served item : served) {
            for (String className : classNames(item.remappedJar())) {
                Mod mod;
                Class<?> type;
                try {
                    type = Class.forName(className, false, Fabric1211ForgeLifecycle.class.getClassLoader());
                    mod = type.getAnnotation(Mod.class);
                } catch (Throwable t) {
                    continue; // not loadable as a type (yet): skip, the probe of the mod will show the error
                }
                if (mod == null) continue;
                if (start(gameDir, type, mod, item)) started++;
            }
        }
        return started;
    }

    private static boolean start(Path gameDir, Class<?> type, Mod mod, Fabric1211LegacyMods.Served item) {
        String modId = mod.modid();
        try {
            ModMetadata meta = new ModMetadata();
            meta.setModId(modId);
            meta.setName(mod.name().isEmpty() ? modId : mod.name());
            meta.setVersion(mod.version());
            meta.setDescription("legacy Forge mod served by legacyconnector-fabric from " + item.mod().jar().getFileName());

            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object instance = constructor.newInstance();

            List<Method> handlers = new ArrayList<>();
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Mod.EventHandler.class)) handlers.add(method);
            }
            File config = gameDir.resolve("config").resolve(modId + ".cfg").toFile();
            invokeStage(handlers, instance, new FMLPreInitializationEvent(meta, config));
            invokeStage(handlers, instance, new FMLInitializationEvent(meta));
            invokeStage(handlers, instance, new FMLPostInitializationEvent(meta));

            STARTED.add(modId);
            Fabric1211LegacyMods.log("forge lifecycle: " + modId + " (" + type.getName() + ", version " + mod.version()
                    + ", mcversion " + mod.mcversion() + "): preInit>init>postInit (" + handlers.size() + " handlers)");
            return true;
        } catch (Throwable t) {
            Throwable cause = t;
            if (cause.getClass().getName().equals("java.lang.reflect.InvocationTargetException") && cause.getCause() != null) {
                cause = cause.getCause();
            }
            Fabric1211LegacyMods.log("forge lifecycle FAILED for " + modId + ": " + cause);
            return false;
        }
    }

    private static void invokeStage(List<Method> handlers, Object instance, Object event) throws Exception {
        for (Method method : handlers) {
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length == 1 && parameters[0].isInstance(event)) {
                method.setAccessible(true);
                method.invoke(instance, event);
            }
        }
    }

    private static List<String> classNames(Path jar) {
        List<String> names = new ArrayList<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!entry.isDirectory() && name.endsWith(".class") && !name.endsWith("module-info.class")) {
                    names.add(name.substring(0, name.length() - 6).replace('/', '.'));
                }
            }
        } catch (Exception e) {
            Fabric1211LegacyMods.log("cannot scan " + jar.getFileName() + " for @Mod classes: " + e);
        }
        return names;
    }
}