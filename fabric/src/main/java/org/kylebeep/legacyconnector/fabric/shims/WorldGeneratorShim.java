package org.kylebeep.legacyconnector.fabric.shims;

/**
 * Legacy 1.12.2 {@code WorldGenerator} compatibility shim. The host {@code Feature} (class_3031) takes a
 * Codec constructor and is abstract; 1.12.2 generators extend {@code WorldGenerator} with a no-arg
 * constructor. The build maps canonical {@code net/minecraft/world/level/levelgen/feature/Feature} to
 * this class so those generators load.
 */
public abstract class WorldGeneratorShim {
    protected WorldGeneratorShim() {
    }
}
