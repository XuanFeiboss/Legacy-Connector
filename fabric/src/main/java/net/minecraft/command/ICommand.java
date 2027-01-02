package net.minecraft.command;

/**
 * Legacy 1.12.2 {@code net.minecraft.command.ICommand} marker. The host replaced the vanilla command
 * interface with Brigadier; legacy mods still implement or mention this type in signatures, so the
 * translation layer keeps it as an empty compatibility type (commands are not executed on Fabric).
 */
public interface ICommand {
}
