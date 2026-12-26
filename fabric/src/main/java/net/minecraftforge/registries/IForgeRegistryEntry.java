package net.minecraftforge.registries;

/**
 * Forge 1.12.2+ {@code IForgeRegistryEntry} shim, in the package real 1.12.2 mods import
 * ({@code net.minecraftforge.registries.IForgeRegistryEntry}). Kept name-keyed (a String registry name)
 * instead of {@code net.minecraft.util.ResourceLocation} so the shim compiles without the game classes;
 * the full Minecraft-typed surface comes with the stand-ins.
 */
public interface IForgeRegistryEntry<T> {
    /** The registry name the entry was registered under, or null when it has none. */
    String getRegistryName();

    /** Binds the registry name (idempotent; a second call with a different name is ignored). */
    T setRegistryName(String name);
}