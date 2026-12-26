package net.minecraftforge.fml.common.registry;

/**
 * Older (pre-1.12) package alias of {@link net.minecraftforge.registries.IForgeRegistry}. Real 1.12.2
 * mods import the {@code net.minecraftforge.registries} one; this alias keeps older mods resolving
 * against the same registry objects.
 *
 * @deprecated use {@link net.minecraftforge.registries.IForgeRegistry}
 */
@Deprecated
public interface IForgeRegistry<T> extends net.minecraftforge.registries.IForgeRegistry<T> {
}