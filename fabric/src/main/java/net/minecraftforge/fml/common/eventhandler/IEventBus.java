package net.minecraftforge.fml.common.eventhandler;

/**
 * Forge 1.12.2 {@code IEventBus} shim: the interface mods type their bus variables with
 * ({@code private static final IEventBus BUS = MinecraftForge.EVENT_BUS;}). One implementation
 * ({@link EventBus}) serves all three buses.
 */
public interface IEventBus {
    /** Registers a listener instance (its {@code @SubscribeEvent} methods) or a class (its static ones). */
    void register(Object target);

    /** Removes a listener registered before. */
    void unregister(Object target);

    /** Posts the event; returns whether it ended canceled. */
    boolean post(Event event);
}