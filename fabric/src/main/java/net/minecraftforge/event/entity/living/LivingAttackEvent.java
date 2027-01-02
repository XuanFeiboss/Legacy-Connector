package net.minecraftforge.event.entity.living;

import net.minecraft.class_1309;
import net.minecraftforge.fml.common.eventhandler.Cancelable;

@Cancelable
public class LivingAttackEvent extends LivingEvent {
    private final Object source;

    public LivingAttackEvent(class_1309 entity, Object source) {
        super(entity);
        this.source = source;
    }

    public Object getSource() {
        return source;
    }
}
