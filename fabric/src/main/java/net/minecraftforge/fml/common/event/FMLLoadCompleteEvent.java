package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 load-complete event shim (fired after post-initialization). */
public class FMLLoadCompleteEvent extends FMLStateEvent {
    public FMLLoadCompleteEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}