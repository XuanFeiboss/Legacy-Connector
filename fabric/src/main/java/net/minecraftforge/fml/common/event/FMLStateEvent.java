package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Base of the Forge 1.12.2 lifecycle event shims. */
public abstract class FMLStateEvent {
    private final ModMetadata modMetadata;

    protected FMLStateEvent(ModMetadata modMetadata) {
        this.modMetadata = modMetadata;
    }

    public ModMetadata getModMetadata() {
        return modMetadata;
    }
}
