package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 initialization event shim. */
public class FMLInitializationEvent extends FMLStateEvent {
    public FMLInitializationEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}
