package net.minecraftforge.registries;

import java.util.Collection;

/**
 * Forge 1.12.2+ {@code IForgeRegistry} shim, in the package real 1.12.2 mods import
 * ({@code net.minecraftforge.registries.IForgeRegistry}). The layer keeps a String-keyed in-memory
 * registry so {@code findRegistry(...).getValue} round-trips and {@code RegistryEvent.Register}
 * handlers type-check.
 *
 * <p>The real 1.12.2 interface extends {@code Iterable<V>}; mods do for-each over a registry, so the
 * shim extends it too. The name-keyed surface (String instead of {@code ResourceLocation}) stands in
 * until the stand-in layer supplies the Minecraft types.</p>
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

    /** The value registered under {@code name}, or null. */
    T getValue(String name);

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