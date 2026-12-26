package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 server-stopping event shim. */
public class FMLServerStoppingEvent extends FMLStateEvent {
    public FMLServerStoppingEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}