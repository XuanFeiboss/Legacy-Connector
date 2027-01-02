package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 server-stopped event shim. */
public class FMLServerStoppedEvent extends FMLStateEvent {
    public FMLServerStoppedEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}
