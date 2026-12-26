package org.kylebeep.legacyconnector.fabric;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.ModMetadata;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.relauncher.Side;

/**
 * Minimal Forge 1.12.2 lifecycle on the Fabric host: after the legacy jars were remapped and put on the
 * Knot classpath, it
 * <ol>
 *   <li>registers the {@code @Mod.EventBusSubscriber} classes of the served jars on {@code MinecraftForge.EVENT_BUS};</li>
 *   <li>finds the {@code @Mod} classes, builds a mod instance, injects {@code @SidedProxy} fields
 *       (server side on a dedicated server) and calls the {@code @Mod.EventHandler} methods in Forge
 *       order (preInit, init, postInit) with the shim event objects.</li>
 * </ol>
 *
 * <p>Not yet: the Forge registry system, networking, capabilities, dependency sorting, the client-only startup
 * steps, the rest of {@code FMLCommonHandler}.</p>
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
        ClassLoader loader = Fabric1211ForgeLifecycle.class.getClassLoader();
        List<Class<?>> types = new ArrayList<>();
        for (Fabric1211LegacyMods.Served item : served) {
            for (String className : classNames(item.remappedJar())) {
                try {
                    types.add(Class.forName(className, false, loader));
                } catch (Throwable t) {
                    // not loadable as a type (yet): skip; the probe of the mod shows the error
                }
            }
        }

        // Forge registers @Mod.EventBusSubscriber classes before any mod lifecycle runs.
        int subscribers = 0;
        for (Class<?> type : types) {
            if (type.isAnnotationPresent(Mod.EventBusSubscriber.class)) {
                MinecraftForge.EVENT_BUS.register(type);
                subscribers++;
            }
        }
        if (subscribers > 0) {
            Fabric1211LegacyMods.log("forge event bus: " + subscribers + " @Mod.EventBusSubscriber class(es) registered");
        }

        int started = 0;
        for (Class<?> type : types) {
            Mod mod = type.getAnnotation(Mod.class);
            if (mod == null) continue;
            if (start(gameDir, type, mod)) started++;
        }
        return started;
    }

    private static boolean start(Path gameDir, Class<?> type, Mod mod) {
        String modId = mod.modid();
        try {
            ModMetadata meta = new ModMetadata();
            meta.setModId(modId);
            meta.setName(mod.name().isEmpty() ? modId : mod.name());
            meta.setVersion(mod.version());
            meta.setDescription("legacy Forge mod served by legacyconnector-fabric");

            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object instance = constructor.newInstance();
            int proxies = injectProxies(type, instance);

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
                    + ", mcversion " + mod.mcversion() + "): preInit>init>postInit (" + handlers.size() + " handlers, "
                    + proxies + " proxy fields on " + FMLCommonHandler.instance().getSide() + ")");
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

    /** Injects {@code @SidedProxy} fields of the mod instance with the proxy class of the running side. */
    private static int injectProxies(Class<?> type, Object instance) throws Exception {
        int injected = 0;
        Side side = FMLCommonHandler.instance().getSide();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                SidedProxy proxy = field.getAnnotation(SidedProxy.class);
                if (proxy == null) continue;
                String name = side == Side.CLIENT ? proxy.clientSide() : proxy.serverSide();
                if (name.isEmpty()) continue;
                Class<?> proxyType = Class.forName(name, true, type.getClassLoader());
                Constructor<?> constructor = proxyType.getDeclaredConstructor();
                constructor.setAccessible(true);
                field.setAccessible(true);
                field.set(instance, constructor.newInstance());
                injected++;
            }
        }
        return injected;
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