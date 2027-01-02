package net.minecraftforge.fml.common.event;

import net.minecraft.command.ICommand;
import net.minecraftforge.fml.common.ModMetadata;

/**
 * Forge 1.12.2 server-starting event shim. Mods handle it to do work that needs a running server
 * (loading server-side data, registering tick handlers). {@code registerServerCommand} accepts the
 * legacy command interface but does not register a Brigadier command.
 */
public class FMLServerStartingEvent extends FMLStateEvent {
    public FMLServerStartingEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }

    public void registerServerCommand(ICommand command) {
    }
}