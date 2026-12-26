package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.ModMetadata;
import net.minecraftforge.fml.relauncher.Side;

/** Base of the Forge 1.12.2 lifecycle event shims. */
public abstract class FMLStateEvent {
    private final ModMetadata modMetadata;

    protected FMLStateEvent(ModMetadata modMetadata) {
        this.modMetadata = modMetadata;
    }

    public ModMetadata getModMetadata() {
        return modMetadata;
    }

    /** The side this event is delivered on (Forge 1.12.2 state events expose the running side). */
    public Side getSide() {
        return FMLCommonHandler.instance().getSide();
    }
}
