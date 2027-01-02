package net.minecraft.entity;

import net.minecraft.class_1297;
import net.minecraft.class_2960;
import net.minecraft.class_7923;

/**
 * Legacy 1.12.2 {@code EntityList} compatibility surface. The class was folded into {@code EntityType} in
 * 1.13, so the translation layer keeps old mod bytecode pointing at {@code net/minecraft/entity/EntityList};
 * this class (packaged in the Fabric host jar) answers the two registry-key lookups legacy mods use
 * ({@code getKey(Class)} / {@code getKey(Entity)}) from the host entity-type registry.
 *
 * <p>Compiled against the compile-only intermediary stubs and never remapped: the host classes are already
 * intermediary names ({@code class_1297} = Entity, {@code class_7923} = BuiltInRegistries,
 * {@code class_7922} = DefaultedRegistry / class_2378 = Registry). Kept in the jar by build_fabric.py's
 * shim whitelist.</p>
 */
public final class EntityList {
    private EntityList() {}

    /** 1.12.2 {@code EntityList.getKey(Class<? extends Entity>)} -> registry id of that entity type. */
    public static class_2960 func_191306_a(Class<?> entityClass) {
        if (entityClass == null) return null;
        for (class_2960 id : class_7923.field_41177.method_10235()) { // keySet()
            Object type = class_7923.field_41177.method_10223(id); // get(ResourceLocation)
            if (type != null && entityClass.isInstance(type)) return id;
        }
        return null;
    }

    /** 1.12.2 {@code EntityList.getKey(Entity)} -> registry id of the entity's type. */
    public static class_2960 func_191301_a(class_1297 entity) {
        if (entity == null) return null;
        return class_7923.field_41177.method_10221(entity.method_5864()); // getKey(entity.getType())
    }
}