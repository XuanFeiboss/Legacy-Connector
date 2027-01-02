package net.minecraftforge.fml.common.registry;

/**
 * Legacy-package alias of {@link net.minecraftforge.registries.ForgeRegistries}. Some 1.12.2-era tools and
 * forks imported {@code net.minecraftforge.fml.common.registry.ForgeRegistries}; forwarding the same fields
 * keeps those bytecode references resolvable on the Fabric host.
 */
public final class ForgeRegistries {
    private ForgeRegistries() {}

    public static final net.minecraftforge.registries.IForgeRegistry<Object> BLOCKS =
            net.minecraftforge.registries.ForgeRegistries.BLOCKS;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> ITEMS =
            net.minecraftforge.registries.ForgeRegistries.ITEMS;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> FLUIDS =
            net.minecraftforge.registries.ForgeRegistries.FLUIDS;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> ENTITY_TYPES =
            net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> BLOCK_ENTITY_TYPES =
            net.minecraftforge.registries.ForgeRegistries.BLOCK_ENTITY_TYPES;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> ITEM_GROUP_TYPES =
            net.minecraftforge.registries.ForgeRegistries.ITEM_GROUP_TYPES;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> SOUND_EVENTS =
            net.minecraftforge.registries.ForgeRegistries.SOUND_EVENTS;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> ENCHANTMENTS =
            net.minecraftforge.registries.ForgeRegistries.ENCHANTMENTS;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> BIOMES =
            net.minecraftforge.registries.ForgeRegistries.BIOMES;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> RECIPE_TYPES =
            net.minecraftforge.registries.ForgeRegistries.RECIPE_TYPES;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> POTIONS =
            net.minecraftforge.registries.ForgeRegistries.POTIONS;
    public static final net.minecraftforge.registries.IForgeRegistry<Object> POTION_TYPES =
            net.minecraftforge.registries.ForgeRegistries.POTION_TYPES;
}