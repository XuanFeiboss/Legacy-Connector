package net.minecraftforge.event.world;

import net.minecraft.class_1297;
import net.minecraft.class_1937;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code GetCollisionBoxesEvent} shim (type only). */
public class GetCollisionBoxesEvent extends Event {
    private final class_1937 world;
    private final class_1297 entity;

    public GetCollisionBoxesEvent(class_1937 world, class_1297 entity) {
        this.world = world;
        this.entity = entity;
    }

    public class_1937 getWorld() {
        return world;
    }

    public class_1297 getEntity() {
        return entity;
    }
}
