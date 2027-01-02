package net.minecraftforge.fml.common.registry;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.IForgeRegistryEntry;

/**
 * Forge 1.12.2 {@code GameRegistry} shim (register-time). The real 1.12.2 signatures
 * {@code register(Block)} / {@code register(Item)} / {@code registerBlock(Block, String)} need the
 * Minecraft stand-in types (Block, Item, ItemStack), which the Fabric slice serves together with the
 * class translation; until then the generic, name-keyed surface here is what a served mod can call.
 *
 * <p>Registration is in-memory: the layer records (name -> value) so {@code findRegistry(...).getValue}
 * round-trips, and the lifecycle logs what was registered. It does not create real in-game blocks or
 * items — that bridge is the {@code migrate}/stand-in layer.</p>
 */
public final class GameRegistry {
    private static final Map<Class<?>, IForgeRegistry<?>> REGISTRIES = new ConcurrentHashMap<>();

    private GameRegistry() {}

    /** Forge 1.12.2 world generator registration (accepted, not invoked by the Fabric host). */
    public static void registerWorldGenerator(net.minecraftforge.fml.common.IWorldGenerator generator, int modGenerationWeight) {
    }

    private static final class NamedRegistry<T> implements IForgeRegistry<T> {
        private final Map<String, T> values = new LinkedHashMap<>();

        @Override
        public synchronized void register(T value) {
            if (value instanceof IForgeRegistryEntry<?> entry) {
                net.minecraft.class_2960 registryName = entry.getRegistryName();
                String name = registryName == null ? null : registryName.toString();
                if (name != null && !name.isEmpty()) values.put(name, value);
            }
        }

        @Override
        public synchronized T getValue(String name) {
            return values.get(name);
        }

        @Override
        public synchronized Collection<String> getKeys() {
            return java.util.List.copyOf(values.keySet());
        }

        @Override
        public synchronized Collection<T> getValues() {
            return java.util.List.copyOf(values.values());
        }

        @Override
        public synchronized java.util.Iterator<T> iterator() {
            return getValues().iterator();
        }
    }

    /** The registry of {@code type}, creating it on first use. */
    @SuppressWarnings("unchecked")
    public static <K> IForgeRegistry<K> findRegistry(Class<K> type) {
        return (IForgeRegistry<K>) REGISTRIES.computeIfAbsent(type, t -> new NamedRegistry<K>());
    }

    /** Registers a value whose class names it ({@code name} for an entry without one); returns the value. */
    public static <K> K register(K value) {
        return register(value, nameOf(value));
    }

    /** Registers a value under {@code name} in the registry of its runtime class; returns the value. */
    public static <K> K register(K value, String name) {
        if (value == null) throw new NullPointerException("Cannot register a null value");
        if (value instanceof IForgeRegistryEntry<?> entry) entry.setRegistryName(name);
        IForgeRegistry<K> registry = findRegistry((Class<K>) value.getClass());
        registry.register(value);
        return value;
    }

    /** Registers a value under the {@code modid:path} the given name spells out. */
    public static <K> K register(K value, String modid, String path) {
        return register(value, modid + ":" + path);
    }

    /** 1.12.2 {@code register(Object)}-compatible convenience (same as {@link #register(Object)}). */
    public static void registerObject(Object value) {
        register(value);
    }

    /** The registry name of a value, or a generated {@code legacyconnector:<class>} placeholder. */
    private static String nameOf(Object value) {
        if (value instanceof IForgeRegistryEntry<?> entry && entry.getRegistryName() != null) {
            return entry.getRegistryName().toString();
        }
        return "legacyconnector:" + value.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
    }
}