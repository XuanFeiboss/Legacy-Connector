package net.minecraftforge.fml.common.gameevent;

import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code InputEvent} shim (type only: client key/mouse input). */
public class InputEvent extends Event {
    public static class KeyInputEvent extends InputEvent {
    }

    public static class MouseInputEvent extends InputEvent {
    }
}
