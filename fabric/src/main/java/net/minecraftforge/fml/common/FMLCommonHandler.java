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
}
