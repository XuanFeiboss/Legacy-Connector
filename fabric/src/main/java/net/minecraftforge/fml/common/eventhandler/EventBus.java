package net.minecraftforge.fml.common.eventhandler;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Forge 1.12.2 {@code EventBus} shim (main bus): {@code register(listener)} takes an object (its instance
 * {@code @SubscribeEvent} methods) or a {@code Class} (its static methods, used for
 * {@code @Mod.EventBusSubscriber} classes); {@code post(event)} calls the handlers whose single parameter
 * accepts the event class, HIGHEST priority first; a canceled event only reaches handlers with
 * {@code receiveCanceled = true} (Forge semantics). A listener whose class cannot be linked on this side
 * (client-only bytecode on a dedicated server) is skipped with a log line, and a throwing handler is logged
 * without aborting the remaining handlers - the behaviour of Forge 1.12.2's own event bus.
 */
public class EventBus implements IEventBus {
    private final List<Object> listeners = new CopyOnWriteArrayList<>();

    public void register(Object target) {
        if (target != null && !listeners.contains(target)) listeners.add(target);
    }

    public void unregister(Object target) {
        listeners.remove(target);
    }

    private record Handler(Object listener, Method method, EventPriority priority, boolean receiveCanceled) {}

    /** Posts the event; returns whether it ended canceled. */
    public boolean post(Event event) {
        if (event == null) throw new NullPointerException("Null event!");
        List<Handler> handlers = new ArrayList<>();
        for (Object listener : listeners) {
            Class<?> type = listener instanceof Class<?> clazz ? clazz : listener.getClass();
            try {
                for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                    for (Method method : current.getDeclaredMethods()) {
                        SubscribeEvent annotation = method.getAnnotation(SubscribeEvent.class);
                        if (annotation == null) continue;
                        Class<?>[] parameters = method.getParameterTypes();
                        if (parameters.length != 1 || !parameters[0].isInstance(event)) continue;
                        handlers.add(new Handler(listener instanceof Class<?> ? null : listener, method, annotation.priority(),
                                annotation.receiveCanceled()));
                    }
                }
            } catch (Throwable t) {
                // Reflection links a listener class and resolves every method signature; a listener whose
                // bytecode names client-only host classes (Minecraft, ClientLevel) cannot link on a dedicated
                // server. Forge's ASM event bus never links listeners for events it does not post; skip this
                // listener instead of failing the whole post.
                System.out.println("[legacyconnector-fabric] event bus: listener skipped (" + type.getName() + "): " + t);
            }
        }
        handlers.sort(Comparator.comparingInt(h -> h.priority().ordinal()));
        for (Handler handler : handlers) {
            if (event.isCanceled() && !handler.receiveCanceled()) continue;
            try {
                handler.method().setAccessible(true);
                handler.method().invoke(handler.listener(), event);
            } catch (Throwable t) {
                Throwable cause = t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
                // Forge 1.12.2 EventBus logs a failing handler and keeps dispatching the event.
                System.out.println("[legacyconnector-fabric] event handler " + handler.method().getDeclaringClass().getName()
                        + "." + handler.method().getName() + " failed for " + event.getClass().getName() + ": " + cause);
            }
        }
        return event.isCanceled();
    }
}