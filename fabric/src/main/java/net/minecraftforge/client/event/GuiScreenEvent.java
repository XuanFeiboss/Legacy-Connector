package net.minecraftforge.client.event;

import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code GuiScreenEvent} shim (type only: client GUI screen events). */
public class GuiScreenEvent extends Event {
    public static class InitGuiEvent extends GuiScreenEvent {
    }

    public static class ActionPerformedEvent extends GuiScreenEvent {
    }
}
