package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 server-started event shim (fired after the server finished starting). */
public class FMLServerStartedEvent extends FMLStateEvent {
    public FMLServerStartedEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}