package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 construction event shim. */
public class FMLConstructionEvent extends FMLStateEvent {
    public FMLConstructionEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}