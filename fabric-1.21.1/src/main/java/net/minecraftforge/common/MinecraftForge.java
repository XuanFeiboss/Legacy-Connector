package net.minecraftforge.common;

import net.minecraftforge.fml.common.eventhandler.EventBus;

/** Forge 1.12.2 {@code MinecraftForge} shim: the static event bus the legacy mods post to and register on. */
public class MinecraftForge {
    public static final EventBus EVENT_BUS = new EventBus();

    private MinecraftForge() {}
}
