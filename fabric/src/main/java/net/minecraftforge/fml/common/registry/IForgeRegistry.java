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

    /** The value registered under {@code name}, or null. */
    T getValue(String name);

    /** Every registered name. */
    Collection<String> getKeys();
}