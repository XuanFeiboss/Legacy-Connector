package net.minecraftforge.fml.common;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraftforge.fml.relauncher.Side;

/** Forge 1.12.2 {@code FMLCommonHandler} shim: the few calls mods make at startup (side queries). */
public class FMLCommonHandler {
    private static final FMLCommonHandler INSTANCE = new FMLCommonHandler();

    public static FMLCommonHandler instance() {
        return INSTANCE;
    }

    /** The side this process runs: {@code Side.SERVER} on a dedicated server, {@code Side.CLIENT} in the client. */
    public Side getSide() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT ? Side.CLIENT : Side.SERVER;
    }

    public Side getEffectiveSide() {
        return getSide();
    }

    private static volatile net.minecraft.server.MinecraftServer serverInstance;

    /**
     * 1.12.2: returns the server instance. Fabric's entrypoint runs before the real server object exists, so
     * legacy startup probes get a constructor-less DedicatedServer (its isDedicatedServer() is a constant true).
     */
    public net.minecraft.server.MinecraftServer getMinecraftServerInstance() {
        if (serverInstance == null) {
            try {
                Class<?> dedicated = Class.forName("net.minecraft.class_3176");
                java.lang.reflect.Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                f.setAccessible(true);
                sun.misc.Unsafe unsafe = (sun.misc.Unsafe) f.get(null);
                serverInstance = (net.minecraft.server.MinecraftServer) unsafe.allocateInstance(dedicated);
            } catch (Throwable t) {
                return null;
            }
        }
        return serverInstance;
    }

    // ---- Forge 1.12.2 lifecycle no-ops: mods call them at startup; on the Fabric host there is nothing
    // to drive (window messages, client key/mouse input, renderer reload, branding, explicit exit). ----

    public void computeBranding() {}

    public void processWindowMessages() {}

    public void fireKeyInput() {}

    public void fireMouseInput() {}

    public void reloadRenderers() {}

    public void handleExit(int exitCode) {}

    /** Forge 1.12.2 runs the given task on the main thread; here it runs inline. */
    public static void callFuture(java.util.concurrent.FutureTask<?> task) {
        if (task != null) task.run();
    }

    /** Forge 1.12.2 strips Minecraft formatting codes ({@code §x}) from a string. */
    public static String stripSpecialChars(String str) {
        if (str == null) return null;
        return str.replaceAll("\u00a7.", "");
    }
}
