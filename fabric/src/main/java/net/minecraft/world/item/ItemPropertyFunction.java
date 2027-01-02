package net.minecraft.world.item;

/**
 * Compatibility bridge for 1.12.2 {@code net.minecraft.item.IItemPropertyGetter} (canonicalized by the
 * loader to {@code net/minecraft/world/item/ItemPropertyFunction}). The host moved the client-side
 * property function to {@code net/minecraft/client/renderer/item/ItemPropertyFunction} with a changed
 * signature; keeping the legacy shape available lets legacy item classes and their anonymous
 * implementations load and verify.
 */
public interface ItemPropertyFunction {
    float func_185085_a(net.minecraft.class_1799 stack, net.minecraft.class_1937 world, net.minecraft.class_1309 entity);
}
