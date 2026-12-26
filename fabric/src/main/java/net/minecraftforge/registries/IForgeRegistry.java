package net.minecraftforge.registries;

import java.util.Collection;

/**
 * Forge 1.12.2+ {@code IForgeRegistry} shim, in the package real 1.12.2 mods import
 * ({@code net.minecraftforge.registries.IForgeRegistry}). The layer keeps a String-keyed in-memory
 * registry so {@code findRegistry(...).getValue} round-trips and {@code RegistryEvent.Register}
 * handlers type-check.
 *
 * <p>1.12.2's lookups take {@code ResourceLocation}; the shim declares those with the compile-only
 * intermediary stub {@code net.minecraft.class_2960} (see {@link IForgeRegistryEntry}) and routes them
 * to the String-keyed store. The real 1.12.2 interface extends {@code Iterable<V>}; the shim does too.</p>
 */
public interface IForgeRegistry<T> extends Iterable<T> {
    /** Registers a value under its {@link IForgeRegistryEntry#getRegistryName()}, else ignores it. */
    void register(T value);

    /** Registers every given value (Forge 1.12.2 {@code registerAll}). */
    @SuppressWarnings("unchecked")
    default void registerAll(T... values) {
        if (values == null) return;
        for (T value : values) {
            if (value != null) register(value);
        }
    }

    /** Registers every value of the collection. */
    default void registerAll(Collection<T> values) {
        if (values == null) return;
        for (T value : values) {
            if (value != null) register(value);
        }
    }

    /** The value registered under {@code name} ({@code "modid:path"}), or null. */
    T getValue(String name);

    /** 1.12.2 lookup by ResourceLocation. */
    default T getValue(net.minecraft.class_2960 name) {
        return name == null ? null : getValue(name.toString());
    }

    /** True when {@code name} is registered (1.12.2 {@code containsKey}). */
    default boolean containsKey(String name) {
        return name != null && getValue(name) != null;
    }

    /** 1.12.2 {@code containsKey(ResourceLocation)}. */
    default boolean containsKey(net.minecraft.class_2960 name) {
        return name != null && containsKey(name.toString());
    }

    /** 1.12.2 {@code getKey(value)}: the registry name of a value, or null. */
    default net.minecraft.class_2960 getKey(T value) {
        if (value == null) return null;
        for (java.util.Map.Entry<String, T> entry : getEntries()) {
            if (entry.getValue() == value || entry.getValue().equals(value)) {
                return net.minecraft.class_2960.method_60654(entry.getKey());
            }
        }
        return null;
    }

    /** Every registered name. */
    Collection<String> getKeys();

    /** Every registered value, in registration order. */
    Collection<T> getValues();

    /** 1.12.2 {@code getEntries()}: every (name, value) pair. */
    default java.util.Set<java.util.Map.Entry<String, T>> getEntries() {
        java.util.Set<java.util.Map.Entry<String, T>> out = new java.util.LinkedHashSet<>();
        for (String key : getKeys()) out.add(new java.util.AbstractMap.SimpleImmutableEntry<>(key, getValue(key)));
        return out;
    }
}
