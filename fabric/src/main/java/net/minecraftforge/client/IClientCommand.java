package net.minecraftforge.client;

import net.minecraft.command.ICommandSender;

/**
 * Forge 1.12.2 {@code net.minecraftforge.client.IClientCommand} marker (client-only command interface).
 */
public interface IClientCommand {
    boolean allowUsageWithoutPrefix(ICommandSender sender, String command);
}
