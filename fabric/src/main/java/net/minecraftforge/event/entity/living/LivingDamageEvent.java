package net.minecraftforge.event.entity.living;

import net.minecraft.class_1309;
import net.minecraftforge.fml.common.eventhandler.Cancelable;

@Cancelable
public class LivingDamageEvent extends LivingEvent {
    private final Object source;
    private float amount;

    public LivingDamageEvent(class_1309 entity, Object source, float amount) {
        super(entity);
        this.source = source;
        this.amount = amount;
    }

    public Object getSource() {
        return source;
    }

    public float getAmount() {
        return amount;
    }

    public void setAmount(float amount) {
        this.amount = amount;
    }
}
