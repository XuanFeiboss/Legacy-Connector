package net.minecraftforge.event.entity;

import net.minecraft.class_1297;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code EntityMountEvent} shim (type only). */
@Cancelable
public class EntityMountEvent extends Event {
    private final class_1297 entity;
    private final class_1297 mount;

    public EntityMountEvent(class_1297 entity, class_1297 mount) {
        this.entity = entity;
        this.mount = mount;
    }

    public class_1297 getEntity() {
        return entity;
    }

    public class_1297 getMount() {
        return mount;
    }
}
