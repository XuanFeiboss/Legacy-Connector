package net.minecraftforge.event.world;

import net.minecraft.class_1937;
import net.minecraft.class_2338;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code BlockEvent} shim (type only): {@code BlockEvent.BreakEvent} carries the world
 * (Level {@code class_1937}) and the block position (BlockPos {@code class_2338}); both intermediary
 * names are shared by the 1.21.1 and 1.21.11 hosts. The host does not post block events.
 */
public class BlockEvent extends Event {
    private final class_1937 world;
    private final class_2338 pos;

    public BlockEvent(class_1937 world, class_2338 pos) {
        this.world = world;
        this.pos = pos;
    }

    public class_1937 getWorld() {
        return world;
    }

    public class_2338 getPos() {
        return pos;
    }

    @Cancelable
    public static class BreakEvent extends BlockEvent {
        public BreakEvent(class_1937 world, class_2338 pos) {
            super(world, pos);
        }
    }

    @Cancelable
    public static class PlaceEvent extends BlockEvent {
        public PlaceEvent(class_1937 world, class_2338 pos) {
            super(world, pos);
        }
    }
}
