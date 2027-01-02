package net.minecraftforge.client.event;

import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code RenderPlayerEvent} shim (type only: client player renderer). */
public abstract class RenderPlayerEvent extends Event {
    public static class Pre extends RenderPlayerEvent {
        @Cancelable
        public static class CancelablePre extends Pre {}
    }
}
