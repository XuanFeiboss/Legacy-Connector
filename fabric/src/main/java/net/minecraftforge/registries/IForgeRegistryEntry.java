package net.minecraftforge.registries;

/**
 * Forge 1.12.2 {@code IForgeRegistryEntry} shim, in the package real 1.12.2 mods import.
 *
 * <p>1.12.2 signatures are ResourceLocation-typed ({@code setRegistryName(ResourceLocation)},
 * {@code getRegistryName(): ResourceLocation}). The shim compiles against the compile-only stub
 * {@code fabric/compile-stubs/java/net/minecraft/class_2960.java} — the Fabric host's intermediary
 * name of ResourceLocation — so the descriptors written here are exactly the ones the remapped legacy
 * bytecode asks for, and at run time Minecraft's real ResourceLocation is that class. The String
 * helpers go through the class's public static factories {@code method_60655} / {@code method_60654}
 * (Mojang {@code fromNamespaceAndPath} / {@code parse}): ResourceLocation's constructors are private
 * since 1.21.</p>
 */
public interface IForgeRegistryEntry<T> {
    /** Binds the registry name (1.12.2 signature: {@code ResourceLocation}). */
    T setRegistryName(net.minecraft.class_2960 name);

    /** The registry name the entry was registered under, or null when it has none. */
    net.minecraft.class_2960 getRegistryName();

    /** 1.12.2 helper: the entry's registry type; the in-memory shim registries do not need it (null). */
    default Class<T> getRegistryType() {
        return null;
    }

    /** 1.12.2 default helper: {@code setRegistryName("modid:path")}. */
    default T setRegistryName(String name) {
        if (name == null) throw new NullPointerException("registry name");
        int i = name.indexOf(':');
        if (i <= 0) throw new IllegalArgumentException("Invalid registry name '" + name + "' (expected modid:path)");
        return setRegistryName(net.minecraft.class_2960.method_60655(name.substring(0, i), name.substring(i + 1)));
    }

    /** 1.12.2 default helper: {@code setRegistryName("modid", "path")}. */
    default T setRegistryName(String modid, String path) {
        return setRegistryName(net.minecraft.class_2960.method_60655(modid, path));
    }

    /**
     * Forge 1.12.2 nested base class {@code IForgeRegistryEntry.Impl}: mods extend it so a field
     * ({@code extends IForgeRegistryEntry.Impl<MyItem>}) already carries the registry-name plumbing.
     */
    class Impl<T extends IForgeRegistryEntry<T>> implements IForgeRegistryEntry<T> {
        private net.minecraft.class_2960 registryName;

        @Override
        @SuppressWarnings("unchecked")
        public T setRegistryName(net.minecraft.class_2960 name) {
            this.registryName = name;
            return (T) this;
        }

        @Override
        public net.minecraft.class_2960 getRegistryName() {
            return registryName;
        }
    }
}
