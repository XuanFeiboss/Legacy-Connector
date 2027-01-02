package org.kylebeep.legacyconnector.fabric;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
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
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerAboutToStartEvent;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppedEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import net.minecraftforge.fml.relauncher.Side;
import org.kylebeep.legacyconnector.fabric.hooks.LegacyHooks;

/**
 * Minimal Forge 1.12.2 lifecycle on the Fabric host: after the legacy jars were remapped and put on the
 * Knot classpath, it
 * <ol>
 *   <li>registers the {@code @Mod.EventBusSubscriber} classes of the served jars on {@code MinecraftForge.EVENT_BUS}
 *       (only those whose {@code value} side list includes the running side);</li>
 *   <li>finds the {@code @Mod} classes, builds a mod instance (a static {@code @Mod.InstanceFactory} method
 *       when present, else the no-arg constructor), injects {@code @SidedProxy} fields (the proxy class of
 *       the running side) and {@code @Mod.Instance} fields (mod instance, or mod id on a String field);</li>
 *   <li>calls the {@code @Mod.EventHandler} methods in Forge order: preInit, init, postInit (with the shim
 *       event objects), then loadComplete and the server lifecycle handlers that follow them: serverAboutToStart,
 *       serverStarting, serverStarted. The server events are dispatched right after loadComplete during game
 *       init, because the Fabric host has no separate server-start entrypoint before the world loads.</li>
 * </ol>
 *
 * <p>Not yet: the Forge registry events, real networking (the {@code SimpleNetworkWrapper} shim records
 * channels only), capabilities, dependency sorting, the client-only startup steps, the rest of
 * {@code FMLCommonHandler}. {@link #fireServerStopping()} posts {@code FMLServerStoppingEvent} to the handlers
 * collected at start, for a host that has a server-stopping hook.</p>
 */
public final class FabricForgeLifecycle {
    private static final List<String> STARTED = new ArrayList<>();
    private static final List<Method> STOPPING_HANDLERS = new ArrayList<>();
    private static final List<Object> STOPPING_INSTANCES = new ArrayList<>();
    private static final List<Method> STOPPED_HANDLERS = new ArrayList<>();
    private static final List<Object> STOPPED_INSTANCES = new ArrayList<>();

    private FabricForgeLifecycle() {}

    /** Mod ids whose {@code @Mod} class was constructed and taken through the lifecycle stages. */
    public static synchronized List<String> started() {
        return List.copyOf(STARTED);
    }

    /** Finds and starts every {@code @Mod} class of the served legacy jars. Returns the number of mods started. */
    public static synchronized int run(Path gameDir, List<FabricLegacyMods.Served> served) {
        STARTED.clear();
        STOPPING_HANDLERS.clear();
        STOPPING_INSTANCES.clear();
        STOPPED_HANDLERS.clear();
        STOPPED_INSTANCES.clear();
        ClassLoader loader = FabricForgeLifecycle.class.getClassLoader();
        List<Class<?>> types = new ArrayList<>();
        java.util.Map<Class<?>, File> sourceJars = new java.util.IdentityHashMap<>();
        int skipped = 0;
        for (FabricLegacyMods.Served item : served) {
            File sourceJar = item.mod().jar().toFile();
            for (String className : classNames(item.remappedJar())) {
                try {
                    Class<?> type = Class.forName(className, false, loader);
                    types.add(type);
                    sourceJars.put(type, sourceJar);
                } catch (Throwable t) {
                    // not loadable as a type (missing supertype / interface): skip; the mod may still start
                    skipped++;
                    if (skipped <= 20) {
                        FabricLegacyMods.log("type not loadable: " + className + " (" + sourceJar.getName() + "): " + t);
                    }
                }
            }
        }

        // Forge registers @Mod.EventBusSubscriber classes before any mod lifecycle runs.
        int subscribers = 0;
        for (Class<?> type : types) {
            Mod.EventBusSubscriber subscriber = type.getAnnotation(Mod.EventBusSubscriber.class);
            if (subscriber == null) continue;
            if (servesSide(subscriber.value())) {
                MinecraftForge.EVENT_BUS.register(type);
                subscribers++;
            }
        }
        if (subscribers > 0) {
            FabricLegacyMods.log("forge event bus: " + subscribers + " @Mod.EventBusSubscriber class(es) registered");
        }

        int started = 0;
        LegacyHooks.openLegacyRegistries();
        try {
            for (Class<?> type : types) {
                Mod mod = type.getAnnotation(Mod.class);
                if (mod == null) continue;
                if (start(gameDir, type, mod, sourceJars.get(type))) started++;
            }
        } finally {
            LegacyHooks.restoreLegacyRegistries();
        }
        return started;
    }

    /** True when the subscriber runs on this side ({@code value} empty means both sides, Forge 1.12.2 semantics). */
    private static boolean servesSide(Side[] sides) {
        if (sides == null || sides.length == 0) return true;
        Side side = FMLCommonHandler.instance().getSide();
        for (Side candidate : sides) {
            if (candidate == side) return true;
        }
        return false;
    }

    private static boolean start(Path gameDir, Class<?> type, Mod mod, File sourceFile) {
        String modId = mod.modid();
        try {
            ModMetadata meta = new ModMetadata();
            meta.setModId(modId);
            meta.setName(mod.name().isEmpty() ? modId : mod.name());
            meta.setVersion(mod.version());
            meta.setDescription("legacy Forge mod served by legacyconnector-fabric");

            Object instance = createInstance(type);
            int proxies = injectProxies(type, instance);
            int instances = injectInstances(type, instance, modId);

            List<Method> handlers = new ArrayList<>();
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Mod.EventHandler.class)) handlers.add(method);
            }
            File config = gameDir.resolve("config").resolve(modId + ".cfg").toFile();
            List<String> stages = new ArrayList<>();
            String phase = "preInit";
            try {
                dispatch(handlers, instance, new FMLPreInitializationEvent(meta, config, sourceFile), "preInit", stages);
                phase = "init";
                dispatch(handlers, instance, new FMLInitializationEvent(meta), "init", stages);
                phase = "postInit";
                dispatch(handlers, instance, new FMLPostInitializationEvent(meta), "postInit", stages);
                phase = "loadComplete";
                dispatch(handlers, instance, new FMLLoadCompleteEvent(meta), "loadComplete", stages);
                phase = "serverAboutToStart";
                dispatch(handlers, instance, new FMLServerAboutToStartEvent(meta), "serverAboutToStart", stages);
                phase = "serverStarting";
                dispatch(handlers, instance, new FMLServerStartingEvent(meta), "serverStarting", stages);
                phase = "serverStarted";
                dispatch(handlers, instance, new FMLServerStartedEvent(meta), "serverStarted", stages);
            } catch (Throwable t) {
                Throwable cause = unwrap(t);
                String missing = clientOnlyMissing(cause);
                if (missing != null) {
                    // Dedicated server has no client classes (Minecraft, Screen, ClientLevel). A mod whose
                    // server-unused handler path touches them (client tooltip handler, missing-Mixin warning
                    // GUI) stops here; on a real client these branches would load normally.
                    FabricLegacyMods.log("forge lifecycle: " + modId + " (" + type.getName() + ", version " + mod.version()
                            + ", mcversion " + mod.mcversion() + "): client-only on dedicated server, skipped at "
                            + phase + " (missing " + missing + "; ran " + String.join(">", stages) + ")");
                    StringBuilder frames = new StringBuilder("client-only trace ");
                    StackTraceElement[] st = cause.getStackTrace();
                    for (int i = 0; i < Math.min(6, st.length); i++) frames.append(i == 0 ? "" : " <- ").append(st[i]);
                    FabricLegacyMods.log(frames.toString());
                    return true;
                }
                throw t;
            }
            for (Method method : handlers) {
                Class<?>[] parameters = method.getParameterTypes();
                if (parameters.length == 1 && parameters[0].isAssignableFrom(FMLServerStoppingEvent.class)) {
                    STOPPING_HANDLERS.add(method);
                    STOPPING_INSTANCES.add(instance);
                }
                if (parameters.length == 1 && parameters[0].isAssignableFrom(FMLServerStoppedEvent.class)) {
                    STOPPED_HANDLERS.add(method);
                    STOPPED_INSTANCES.add(instance);
                }
            }

            STARTED.add(modId);
            FabricLegacyMods.log("forge lifecycle: " + modId + " (" + type.getName() + ", version " + mod.version()
                    + ", mcversion " + mod.mcversion() + "): " + String.join(">", stages) + " (" + handlers.size()
                    + " handlers, " + proxies + " proxy fields, " + instances + " instance fields on "
                    + FMLCommonHandler.instance().getSide() + ")");
            return true;
        } catch (Throwable t) {
            Throwable cause = unwrap(t);
            String missing = clientOnlyMissing(cause);
            if (missing != null) {
                FabricLegacyMods.log("forge lifecycle: " + modId + " (" + type.getName() + ", version " + mod.version()
                        + ", mcversion " + mod.mcversion() + "): client-only on dedicated server, skipped at start "
                        + "(missing " + missing + ")");
                return true;
            }
            FabricLegacyMods.log("forge lifecycle FAILED for " + modId + ": " + cause);
            StackTraceElement[] trace = cause.getStackTrace();
            for (int i = 0; i < Math.min(4, trace.length); i++) {
                FabricLegacyMods.log("    at " + trace[i]);
            }
            return false;
        }
    }

    /** Builds the mod instance: the static {@code @Mod.InstanceFactory} method when there is one, else the no-arg constructor. */
    private static Object createInstance(Class<?> type) throws Exception {
        for (Method method : type.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Mod.InstanceFactory.class)) continue;
            if (!Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 0) continue;
            method.setAccessible(true);
            return method.invoke(null);
        }
        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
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
                if (name.isEmpty()) {
                    // Forge 1.12.2 ProxyInjector default when the annotation names no class: the declaring
                    // class plus $ClientProxy / $ServerProxy (Better Than Mending, ...).
                    name = current.getName() + (side == Side.CLIENT ? "$ClientProxy" : "$ServerProxy");
                }
                Class<?> proxyType;
                try {
                    proxyType = Class.forName(name, true, type.getClassLoader());
                } catch (ClassNotFoundException | NoClassDefFoundError e) {
                    FabricLegacyMods.log("sided proxy class missing for " + current.getName() + "." + field.getName() + ": " + name + " (" + e + ")");
                    continue;
                }
                Constructor<?> constructor = proxyType.getDeclaredConstructor();
                constructor.setAccessible(true);
                field.setAccessible(true);
                // A static proxy field is shared by the class; an instance field takes the value on the instance.
                field.set(Modifier.isStatic(field.getModifiers()) ? null : instance, constructor.newInstance());
                injected++;
            }
        }
        return injected;
    }

    /**
     * Injects {@code @Mod.Instance} fields: a field whose type is assignable from {@code String} receives the
     * mod id, any other field receives the mod instance (Forge 1.12.2 semantics).
     */
    private static int injectInstances(Class<?> type, Object instance, String modId) throws Exception {
        int injected = 0;
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!field.isAnnotationPresent(Mod.Instance.class)) continue;
                field.setAccessible(true);
                Object target = Modifier.isStatic(field.getModifiers()) ? null : instance;
                Object value;
                if (field.getType() == String.class) {
                    value = modId;
                } else if (field.getType().isInstance(instance)) {
                    value = instance;
                } else {
                    continue;
                }
                field.set(target, value);
                injected++;
            }
        }
        return injected;
    }

    /** Calls every handler that takes the event; records the stage name when at least one handler ran. */
    private static void dispatch(List<Method> handlers, Object instance, Object event, String stage, List<String> stages)
            throws Exception {
        boolean ran = false;
        for (Method method : handlers) {
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length == 1 && parameters[0].isInstance(event)) {
                method.setAccessible(true);
                method.invoke(instance, event);
                ran = true;
            }
        }
        if (ran) stages.add(stage);
    }

    /** Posts the server-stopping event to the handlers collected at start (called when the host stops a server). */
    public static synchronized int fireServerStopping() {
        FMLServerStoppingEvent event = new FMLServerStoppingEvent(new ModMetadata());
        int called = 0;
        for (int i = 0; i < STOPPING_HANDLERS.size(); i++) {
            try {
                Method method = STOPPING_HANDLERS.get(i);
                method.setAccessible(true);
                method.invoke(STOPPING_INSTANCES.get(i), event);
                called++;
            } catch (Throwable t) {
                FabricLegacyMods.log("forge serverStopping handler failed: " + t);
            }
        }
        if (called > 0) FabricLegacyMods.log("forge lifecycle: serverStopping (" + called + " handlers)");
        FMLServerStoppedEvent stopped = new FMLServerStoppedEvent(new ModMetadata());
        int stoppedCalled = 0;
        for (int i = 0; i < STOPPED_HANDLERS.size(); i++) {
            try {
                Method method = STOPPED_HANDLERS.get(i);
                method.setAccessible(true);
                method.invoke(STOPPED_INSTANCES.get(i), stopped);
                stoppedCalled++;
            } catch (Throwable t) {
                FabricLegacyMods.log("forge serverStopped handler failed: " + t);
            }
        }
        if (stoppedCalled > 0) FabricLegacyMods.log("forge lifecycle: serverStopped (" + stoppedCalled + " handlers)");
        return called + stoppedCalled;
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
            FabricLegacyMods.log("cannot scan " + jar.getFileName() + " for @Mod classes: " + e);
        }
        return names;
    }

    /** Unwraps reflection wrappers (InvocationTargetException / ExceptionInInitializerError) to the real cause. */
    private static Throwable unwrap(Throwable t) {
        Throwable cause = t;
        while (cause != null && (cause.getClass().getName().equals("java.lang.reflect.InvocationTargetException")
                || cause instanceof ExceptionInInitializerError) && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    /** Host classes that only exist on a Fabric client (Minecraft, Screen, ClientLevel, KeyBinding). */
    private static final java.util.Set<String> CLIENT_ONLY_HOST = java.util.Set.of(
            "net.minecraft.class_310", "net.minecraft.class_437", "net.minecraft.class_638", "net.minecraft.class_3042");

    /** Client-only host intermediary names (generated resource: net/minecraft/client/* etc.). */
    private static java.util.Set<String> clientOnlyIntermediary;

    private static boolean isClientOnlyHost(String dotted) {
        if (CLIENT_ONLY_HOST.contains(dotted)) return true;
        if (clientOnlyIntermediary == null) {
            java.util.Set<String> names = new java.util.HashSet<>(CLIENT_ONLY_HOST);
            try (java.io.InputStream in = FabricForgeLifecycle.class.getResourceAsStream("/legacyconnector/fabric/client-only-intermediary.txt")) {
                if (in != null) {
                    for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                        if (!line.isBlank()) names.add(line.trim());
                    }
                }
            } catch (java.io.IOException ignored) {
            }
            clientOnlyIntermediary = names;
        }
        return clientOnlyIntermediary.contains(dotted);
    }

    /** The missing client-only class name when {@code t} is a client-class linkage error, else null. */
    private static String clientOnlyMissing(Throwable t) {
        for (Throwable cause = t; cause != null; cause = cause.getCause()) {
            String name = null;
            if (cause instanceof NoClassDefFoundError || cause instanceof ClassNotFoundException) {
                name = cause.getMessage();
            }
            if (name == null) continue;
            String dotted = name.replace('/', '.');
            if (dotted.startsWith("net.minecraft.client.") || isClientOnlyHost(dotted)) return dotted;
        }
        return null;
    }
}
