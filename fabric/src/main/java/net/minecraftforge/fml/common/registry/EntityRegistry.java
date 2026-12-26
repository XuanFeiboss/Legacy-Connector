package net.minecraftforge.fml.common.registry;

/**
 * Forge 1.12.2 {@code EntityRegistry} shim: mod entity registration is recorded only (the Fabric host has no
 * Forge entity registry); enough for a legacy mod's {@code preInit} registration calls to run.
 */
public class EntityRegistry {
    private EntityRegistry() {}

    public static void registerModEntity(net.minecraft.class_2960 registryName, Class<?> entityClass, String entityName,
            int id, Object mod, int trackingRange, int updateFrequency, boolean sendsVelocityUpdates) {
    }

    public static void registerModEntity(net.minecraft.class_2960 registryName, Class<?> entityClass, String entityName,
            int id, Object mod, int trackingRange, int updateFrequency, boolean sendsVelocityUpdates, int eggPrimary,
            int eggSecondary) {
    }

    public static void registerEgg(net.minecraft.class_2960 name, int primary, int secondary) {
    }

    public static void addSpawn(Class<?> entityClass, int weightedProb, int min, int max, net.minecraft.class_1311 typeOfCreature,
            net.minecraft.class_1959... biomes) {
    }

    public static void addSpawn(String entityName, int weightedProb, int min, int max, net.minecraft.class_1311 typeOfCreature,
            net.minecraft.class_1959... biomes) {
    }

    public static void removeSpawn(Class<?> entityClass, net.minecraft.class_1311 typeOfCreature,
            net.minecraft.class_1959... biomes) {
    }

    public static void removeSpawn(String entityName, net.minecraft.class_1311 typeOfCreature,
            net.minecraft.class_1959... biomes) {
    }
}
