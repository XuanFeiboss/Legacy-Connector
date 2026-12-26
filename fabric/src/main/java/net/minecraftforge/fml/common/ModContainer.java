package net.minecraftforge.fml.common;

/**
 * Forge 1.12.2 {@code ModContainer} shim: the per-mod descriptor object {@code Loader} hands out
 * ({@code Loader.instance().getIndexedModList().get("othermod").getName()}). It is an interface because
 * real mod bytecode calls these through {@code invokeinterface}.
 */
public interface ModContainer {
    /** The mod id ({@code @Mod(modid = ...)} / Fabric mod id). */
    String getModId();

    /** The display name. */
    String getName();

    /** The mod version string. */
    String getVersion();

    /** The mod instance, or null when the mod has no instance yet (or is a Fabric mod). */
    Object getMod();

    /** The mod's metadata descriptor. */
    ModMetadata getMetadata();
}