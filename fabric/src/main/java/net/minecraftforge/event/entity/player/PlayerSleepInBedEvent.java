package net.minecraftforge.event.entity.player;

import net.minecraft.class_1657;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code PlayerSleepInBedEvent} shim (type only). */
public class PlayerSleepInBedEvent extends PlayerEvent {
    private final Object pos;

    public PlayerSleepInBedEvent(class_1657 player, Object pos) {
        super(player);
        this.pos = pos;
    }

    public Object getPos() {
        return pos;
    }
}
