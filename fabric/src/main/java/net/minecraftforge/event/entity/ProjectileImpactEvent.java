package net.minecraftforge.event.entity;

import net.minecraft.class_1297;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code ProjectileImpactEvent} shim (type only; the host does not post projectile events). */
@Cancelable
public class ProjectileImpactEvent extends Event {
    private final class_1297 projectile;
    private final Object rayTraceResult;

    public ProjectileImpactEvent(class_1297 projectile, Object rayTraceResult) {
        this.projectile = projectile;
        this.rayTraceResult = rayTraceResult;
    }

    public class_1297 getEntity() {
        return projectile;
    }

    public Object getRayTraceResult() {
        return rayTraceResult;
    }

    public static class Arrow extends ProjectileImpactEvent {
        public Arrow(class_1297 projectile, Object rayTraceResult) {
            super(projectile, rayTraceResult);
        }
    }
}
