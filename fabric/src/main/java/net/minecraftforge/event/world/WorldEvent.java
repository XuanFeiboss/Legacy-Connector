package net.minecraftforge.event.world;

import net.minecraft.class_1937;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code WorldEvent} shim with its Load / Save children (type only). */
public class WorldEvent extends Event {
    private final class_1937 world;

    public WorldEvent(class_1937 world) {
        this.world = world;
    }

    public class_1937 getWorld() {
        return world;
    }

    public static class Load extends WorldEvent {
        public Load(class_1937 world) {
            super(world);
        }
    }

    public static class Save extends WorldEvent {
        public Save(class_1937 world) {
            super(world);
        }
    }

    public static class Unload extends WorldEvent {
        public Unload(class_1937 world) {
            super(world);
        }
    }
}
