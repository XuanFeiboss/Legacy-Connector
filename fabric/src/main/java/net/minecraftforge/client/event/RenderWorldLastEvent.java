package net.minecraftforge.client.event;

import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code RenderWorldLastEvent} shim (type only: fired on the client render thread). */
public class RenderWorldLastEvent extends Event {
    public final float partialTicks;

    public RenderWorldLastEvent(float partialTicks) {
        this.partialTicks = partialTicks;
    }
}
