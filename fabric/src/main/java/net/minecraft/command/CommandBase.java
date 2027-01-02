package net.minecraft.command;

/**
 * Legacy 1.12.2 {@code net.minecraft.command.CommandBase} compatibility base. The host has no
 * CommandBase; legacy command classes extend it, so this empty base keeps them loadable.
 */
public abstract class CommandBase implements ICommand {
    protected CommandBase() {
    }
}
