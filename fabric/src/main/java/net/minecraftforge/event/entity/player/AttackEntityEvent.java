package net.minecraftforge.event.entity.player;

import net.minecraft.class_1297;
import net.minecraft.class_1657;
import net.minecraftforge.fml.common.eventhandler.Cancelable;

/** Forge 1.12.2 {@code AttackEntityEvent} shim (type only). */
@Cancelable
public class AttackEntityEvent extends PlayerEvent {
    private final class_1297 target;

    public AttackEntityEvent(class_1657 player, class_1297 target) {
        super(player);
        this.target = target;
    }

    public class_1297 getTarget() {
        return target;
    }
}
