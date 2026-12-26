package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/**
 * Forge 1.12.2 server-starting event shim. Mods handle it to do work that needs a running server
 * (loading server-side data, registering tick handlers). {@code registerServerCommand} needs the
 * Minecraft command types the Fabric slice does not serve yet, so that method is not provided.
 */
public class FMLServerStartingEvent extends FMLStateEvent {
    public FMLServerStartingEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}