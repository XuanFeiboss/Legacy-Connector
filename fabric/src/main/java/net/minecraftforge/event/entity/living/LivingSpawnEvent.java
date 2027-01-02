package net.minecraftforge.event.entity.living;

import net.minecraft.class_1917;
import net.minecraft.class_1937;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code LivingSpawnEvent} shim (type only): mods subscribe to
 * {@code LivingSpawnEvent.SpecialSpawn} ({@code getWorld()} = Level {@code class_1937},
 * {@code getSpawner()} = BaseSpawner {@code class_1917}; both intermediary names are shared by the 1.21.1
 * and 1.21.11 hosts). The host does not post spawn events.
 */
public class LivingSpawnEvent extends Event {
    private final class_1937 world;

    public LivingSpawnEvent(class_1937 world) {
        this.world = world;
    }

    public class_1937 getWorld() {
        return world;
    }

    public static class CheckSpawn extends LivingSpawnEvent {
        public CheckSpawn(class_1937 world) {
            super(world);
        }
    }

    public static class SpecialSpawn extends LivingSpawnEvent {
        private final class_1917 spawner;

        public SpecialSpawn(class_1937 world, class_1917 spawner) {
            super(world);
            this.spawner = spawner;
        }

        public class_1917 getSpawner() {
            return spawner;
        }
    }
}
