package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 post-initialization event shim. */
public class FMLPostInitializationEvent extends FMLStateEvent {
    public FMLPostInitializationEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}
