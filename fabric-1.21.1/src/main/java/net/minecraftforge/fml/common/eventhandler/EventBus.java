package net.minecraftforge.fml.common.eventhandler;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Forge 1.12.2 {@code EventBus} shim (single main bus): {@code register(listener)} remembers the listener
 * object; {@code post(event)} calls every {@code @SubscribeEvent} method of the registered listeners whose
 * single parameter accepts the event's class. Listener priority, cancelling short-circuits and generic
 * type filters of the real bus are not emulated.
 */
public class EventBus {
    private final List<Object> listeners = new CopyOnWriteArrayList<>();

    public void register(Object target) {
        if (target != null && !listeners.contains(target)) listeners.add(target);
    }

    public void unregister(Object target) {
        listeners.remove(target);
    }

    /** Posts the event: calls the matching handlers in registration order; returns whether the event ended canceled. */
    public boolean post(Event event) {
        if (event == null) throw new NullPointerException("Null event!");
        for (Object listener : listeners) {
            for (Class<?> type = listener.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Method method : type.getDeclaredMethods()) {
                    if (!method.isAnnotationPresent(SubscribeEvent.class)) continue;
                    Class<?>[] parameters = method.getParameterTypes();
                    if (parameters.length != 1 || !parameters[0].isInstance(event)) continue;
                    try {
                        method.setAccessible(true);
                        method.invoke(listener, event);
                    } catch (InvocationTargetException e) {
                        Throwable cause = e.getCause() != null ? e.getCause() : e;
                        throw new RuntimeException("Event handler " + type.getName() + "." + method.getName() + " failed for " + event.getClass().getName(), cause);
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException("Cannot call event handler " + type.getName() + "." + method.getName(), e);
                    }
                }
            }
        }
        return event.isCanceled();
    }
}
