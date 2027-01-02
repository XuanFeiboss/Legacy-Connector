package net.minecraftforge.fml.common.gameevent;

import net.minecraft.class_1657;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code fml.common.gameevent.PlayerEvent} shim (type only). */
public class PlayerEvent extends Event {
    private final class_1657 player;

    public PlayerEvent(class_1657 player) {
        this.player = player;
    }

    public class_1657 getEntityPlayer() {
        return player;
    }

    public class_1657 getEntity() {
        return player;
    }

    public static class PlayerLoggedInEvent extends PlayerEvent {
        public PlayerLoggedInEvent(class_1657 player) { super(player); }
    }

    public static class PlayerLoggedOutEvent extends PlayerEvent {
        public PlayerLoggedOutEvent(class_1657 player) { super(player); }
    }

    public static class PlayerRespawnEvent extends PlayerEvent {
        public PlayerRespawnEvent(class_1657 player) { super(player); }
    }

    public static class PlayerChangedDimensionEvent extends PlayerEvent {
        public PlayerChangedDimensionEvent(class_1657 player) { super(player); }
    }
}
