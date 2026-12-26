package net.minecraftforge.event.entity;

import net.minecraft.class_1297;
import net.minecraft.class_1937;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code EntityJoinWorldEvent} shim: fired when an entity is added to a world.
 *
 * <p>{@code class_1297} is Minecraft's Entity and {@code class_1937} its Level (1.12.2 World); both
 * intermediary names are shared by the 1.21.1 and 1.21.11 hosts (compile-only stubs stand in for them at
 * build time and are not packaged). Mods register handlers with {@code @SubscribeEvent}; the host event
 * bus posts events to them by parameter type.</p>
 */
@Cancelable
public class EntityJoinWorldEvent extends Event {
    private final class_1297 entity;
    private final class_1937 world;

    public EntityJoinWorldEvent(class_1297 entity, class_1937 world) {
        this.entity = entity;
        this.world = world;
    }

    /** The world (level) the entity joins. */
    public class_1937 getWorld() {
        return world;
    }

    /** The entity joining the world. */
    public class_1297 getEntity() {
        return entity;
    }
}
