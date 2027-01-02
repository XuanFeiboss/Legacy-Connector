package org.kylebeep.legacyconnector.fabric.shims;

import net.minecraft.class_1291;
import net.minecraft.class_2960;
import net.minecraft.class_4081;

/**
 * Superclass shim for 1.12.2 {@code Potion} subclasses. The host {@code MobEffect} (class_1291) takes a
 * {@code MobEffectCategory} + colour, while 1.12.2 subclasses call {@code super(boolean isBad, int color)}.
 * Only classes whose superclass is legacy MobEffect are rewritten to extend this shim (so ordinary
 * MobEffect references keep the host class). Forge 1.12.2 had Potion implement IForgeRegistryEntry, so
 * the shim carries the registry-name plumbing too; its concrete setter returns IForgeRegistryEntry (the
 * erased Forge signature legacy bytecode asks for) and the compiler adds the Object bridge the shim
 * interface requires.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class MobEffectLegacyCtorShim extends class_1291 implements net.minecraftforge.registries.IForgeRegistryEntry {
    private class_2960 registryName;

    public MobEffectLegacyCtorShim(boolean isBadEffect, int liquidColor) {
        super(isBadEffect ? class_4081.field_18272 : class_4081.field_18271, liquidColor);
    }

    @Override
    public net.minecraftforge.registries.IForgeRegistryEntry setRegistryName(class_2960 name) {
        this.registryName = name;
        return this;
    }

    @Override
    public class_2960 getRegistryName() {
        return registryName;
    }
}
