package org.kylebeep.legacyconnector.fabric.shims;

import net.minecraft.class_2358;
import net.minecraft.class_4970;

/** Superclass shim for 1.12.2 FireBlock subclasses (host FireBlock/BasFireBlock needs Properties). */
public class FireBlockLegacyCtorShim extends class_2358 {
    public FireBlockLegacyCtorShim() {
        super(legacyProperties());
    }

    /** 1.21.11 Block.Properties requires a registry key ("Block id not set"); 1.21.1 has no such requirement. */
    private static class_4970.class_2251 legacyProperties() {
        class_4970.class_2251 props = class_4970.class_2251.method_9637();
        try {
            Class<?> keys = Class.forName("net.minecraft.class_7924");
            Object blockKey = keys.getField("field_41254").get(null);
            for (java.lang.reflect.Method m : props.getClass().getMethods()) {
                if ("method_63500".equals(m.getName()) && m.getParameterCount() == 1) {
                    m.invoke(props, blockKey);
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        return props;
    }
}
