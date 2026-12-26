package net.minecraftforge.fml.common.registry;

import java.util.Collection;

/**
 * Forge 1.12.2 {@code IForgeRegistry} shim: a String-keyed registry the {@link GameRegistry} shim
 * owns. Real values live in the game's registry; here the layer keeps the names so a legacy mod's
 * {@code findRegistry} / {@code getValue} round-trip resolves.
 */
public interface IForgeRegistry<T> {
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
}