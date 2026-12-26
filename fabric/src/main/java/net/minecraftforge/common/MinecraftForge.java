package net.minecraftforge.common;

import net.minecraftforge.fml.common.eventhandler.EventBus;

/** Forge 1.12.2 {@code MinecraftForge} shim: the static event buses the legacy mods post to and register on. */
public class MinecraftForge {
    public static final EventBus EVENT_BUS = new EventBus();
    public static final EventBus TERRAIN_GEN_BUS = new EventBus();
    public static final EventBus ORE_GEN_BUS = new EventBus();

    private MinecraftForge() {}
}