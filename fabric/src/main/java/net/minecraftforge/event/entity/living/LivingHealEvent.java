package net.minecraftforge.event.entity.living;

import net.minecraft.class_1309;
import net.minecraftforge.fml.common.eventhandler.Cancelable;

/** Forge 1.12.2 {@code LivingHealEvent} shim (type only). */
@Cancelable
public class LivingHealEvent extends LivingEvent {
    private float amount;

    public LivingHealEvent(class_1309 entity, float amount) {
        super(entity);
        this.amount = amount;
    }

    public float getAmount() {
        return amount;
    }

    public void setAmount(float amount) {
        this.amount = amount;
    }
}
