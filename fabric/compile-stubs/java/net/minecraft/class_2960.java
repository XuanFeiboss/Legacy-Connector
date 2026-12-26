package net.minecraft;

/**
 * COMPILE-ONLY STUB — never packaged into the jar (build_fabric.py skips {@code net/minecraft/} when
 * zipping; the Fabric host supplies the real class).
 *
 * <p>{@code net.minecraft.class_2960} is the Fabric intermediary name of Minecraft's ResourceLocation,
 * stable across 1.21.1 and 1.21.11. The Forge shim declares its 1.12.2 signatures with this name
 * ({@code IForgeRegistryEntry.setRegistryName(ResourceLocation)} / {@code getRegistryName()}) so the
 * descriptors match what remapped 1.12.2 mod bytecode asks for.</p>
 *
 * <p>Minecraft 1.21 made ResourceLocation's constructors private; the public factories keep the same
 * intermediary names on both hosts (verified against host-intermediary-members.tsv):
 * {@code method_60655} = Mojang {@code fromNamespaceAndPath(String,String)},
 * {@code method_60654} = Mojang {@code parse(String)},
 * {@code method_12829} = Mojang {@code tryParse(String)} (nullable).
 * Everything else the shim needs is {@code Object.toString()}.</p>
 */
public class class_2960 {
    /** {@code ResourceLocation.fromNamespaceAndPath(namespace, path)}. */
    public static class_2960 method_60655(String namespace, String path) {
        return null;
    }

    /** {@code ResourceLocation.parse("namespace:path")}; throws on an invalid id. */
    public static class_2960 method_60654(String id) {
        return null;
    }

    /** {@code ResourceLocation.tryParse("namespace:path")}; null on an invalid id. */
    public static class_2960 method_12829(String id) {
        return null;
    }
}
