package net.minecraftforge.registries;

import net.minecraftforge.fml.common.registry.GameRegistry;

/**
 * Forge 1.13.2+ {@code ForgeRegistries} shim: the well-known registry slots, served by the same
 * {@link GameRegistry} in-memory store. 1.12.2 mods used {@code GameRegistry.findRegistry}; 1.13.2+
 * mods use these fields, so both entry points resolve on the Fabric host.
 */
public final class ForgeRegistries {
    private ForgeRegistries() {}

    public static final IForgeRegistry<Object> BLOCKS = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> ITEMS = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> FLUIDS = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> ENTITY_TYPES = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> BLOCK_ENTITY_TYPES = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> ITEM_GROUP_TYPES = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> SOUND_EVENTS = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> ENCHANTMENTS = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> BIOMES = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> RECIPE_TYPES = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> POTIONS = GameRegistry.findRegistry(Object.class);
    public static final IForgeRegistry<Object> POTION_TYPES = GameRegistry.findRegistry(Object.class);
}