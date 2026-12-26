package net.minecraftforge.event.entity.living;

import net.minecraft.class_1309;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code LivingEvent} shim: base of the per-entity living events, carrying the living entity
 * (Fabric intermediary {@code class_1309} = LivingEntity, shared by 1.21.1 and 1.21.11). The nested
 * {@link LivingUpdateEvent} is the event Mob Sunscreen subscribes to (type only: the host does not post it).
 */
public class LivingEvent extends Event {
    private final class_1309 entityLiving;

    public LivingEvent(class_1309 entityLiving) {
        this.entityLiving = entityLiving;
    }

    /** 1.12.2 name and 1.12.5+ alias both return the living entity. */
    public class_1309 getEntityLiving() {
        return entityLiving;
    }

    public class_1309 getEntity() {
        return entityLiving;
    }

    /** Forge 1.12.2 {@code LivingEvent.LivingUpdateEvent} (cancellable). */
    @Cancelable
    public static class LivingUpdateEvent extends LivingEvent {
        public LivingUpdateEvent(class_1309 entityLiving) {
            super(entityLiving);
        }
    }
}
