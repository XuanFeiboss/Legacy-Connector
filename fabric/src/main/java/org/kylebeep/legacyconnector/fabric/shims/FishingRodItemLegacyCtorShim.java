package org.kylebeep.legacyconnector.fabric.shims;

import net.minecraft.class_1787;
import net.minecraft.class_2960;

/** Superclass shim for 1.12.2 ItemFishingRod subclasses (host FishingRodItem needs Item.Properties). */
public class FishingRodItemLegacyCtorShim extends class_1787
        implements net.minecraftforge.registries.IForgeRegistryEntry<FishingRodItemLegacyCtorShim> {
    private class_2960 legacyRegistryName;

    public FishingRodItemLegacyCtorShim() {
        super(ItemLegacyCtorShim.legacyProperties());
    }

    @Override
    public FishingRodItemLegacyCtorShim setRegistryName(class_2960 name) {
        this.legacyRegistryName = name;
        return this;
    }

    @Override
    public class_2960 getRegistryName() {
        return legacyRegistryName;
    }
}
