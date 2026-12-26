package net.minecraftforge.fml.common;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraftforge.fml.relauncher.Side;
import org.kylebeep.legacyconnector.fabric.FabricLegacyMods;

/**
 * Forge 1.12.2 {@code Loader} shim: what a legacy mod asks about the mod set at startup
 * ({@code Loader.isModLoaded("othermod")}, {@code Loader.instance()}, {@code Loader.isDedicatedServer()}).
 *
 * <p>A mod id counts as loaded when Fabric Loader loaded a mod with that id, when one of the legacy Forge
 * jars the translation layer serves this launch has that id, or when it is {@code minecraft} /
 * {@code forge} (Forge 1.12.2 reports both as loaded).</p>
 */
public class Loader {
    private static final Loader INSTANCE = new Loader();

    private Loader() {}

    public static Loader instance() {
        return INSTANCE;
    }

    /** True when the given mod id is present (Fabric mod, served legacy mod, minecraft or forge). */
    public static boolean isModLoaded(String modid) {
        if (modid == null || modid.isEmpty()) return false;
        if (modid.equals("minecraft") || modid.equals("forge")) return true;
        try {
            if (FabricLoader.getInstance().isModLoaded(modid)) return true;
        } catch (RuntimeException ignored) {
            // malformed id or loader not ready: fall through to the served legacy list
        }
        for (FabricLegacyMods.Served served : FabricLegacyMods.served()) {
            if (served.mod().modId().equals(modid)) return true;
        }
        return false;
    }

    /** True when this process is a dedicated server (Forge 1.12.2 semantics). */
    public static boolean isDedicatedServer() {
        return FMLCommonHandler.instance().getSide() == Side.SERVER;
    }
}