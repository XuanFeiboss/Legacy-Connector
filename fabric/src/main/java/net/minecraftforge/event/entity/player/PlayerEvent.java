package net.minecraftforge.event.entity.player;

import net.minecraft.class_1657;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code PlayerEvent} shim: base of the player events, carrying the reacting player
 * (Fabric intermediary {@code class_1657} = Player, shared by 1.21.1 and 1.21.11). Type only: the host
 * does not post these events yet.
 */
public class PlayerEvent extends Event {
    private final class_1657 player;

    public PlayerEvent() {
        this(null);
    }

    public PlayerEvent(class_1657 player) {
        this.player = player;
    }

    /** 1.12.2 {@code getEntityPlayer()} (and 1.12.5+ {@code getEntity()}) both return the player. */
    public class_1657 getEntityPlayer() {
        return player;
    }

    public class_1657 getEntity() {
        return player;
    }
}