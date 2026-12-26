package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 server-about-to-start event shim (first server lifecycle event). */
public class FMLServerAboutToStartEvent extends FMLStateEvent {
    public FMLServerAboutToStartEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}