package org.kylebeep.legacyconnector.fabric.shims;

import net.minecraft.class_1792;
import net.minecraft.class_2960;

/**
 * Superclass shim for 1.12.2 {@code Item} subclasses. The host {@code Item} requires an
 * {@code Item.Properties}, while 1.12.2 items call the implicit no-arg constructor. Subclasses whose
 * superclass is legacy Item extend this shim; the no-arg constructor supplies default properties.
 */
public class ItemLegacyCtorShim extends class_1792 implements net.minecraftforge.registries.IForgeRegistryEntry<ItemLegacyCtorShim> {
    private class_2960 legacyRegistryName;

    @Override
    public ItemLegacyCtorShim setRegistryName(class_2960 name) {
        this.legacyRegistryName = name;
        return this;
    }

    @Override
    public class_2960 getRegistryName() {
        return legacyRegistryName;
    }

    public ItemLegacyCtorShim() {
        super(legacyProperties());
    }

    /**
     * Modern Item.Properties needs a registry key ("Item id not set"), while 1.12.2 items have none at
     * construction time. Supply the vanilla item registry key as a placeholder; legacy registration later
     * assigns the real id/name through the Forge registry shim.
     */
    public static class_1792.class_1793 legacyProperties() {
        class_1792.class_1793 props = new class_1792.class_1793();
        try {
            Class<?> keys = Class.forName("net.minecraft.class_7924");
            Object itemKey = keys.getField("field_41197").get(null);
            for (java.lang.reflect.Method m : props.getClass().getMethods()) {
                if ("method_63686".equals(m.getName()) && m.getParameterCount() == 1) {
                    m.invoke(props, itemKey);
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        return props;
    }
}
