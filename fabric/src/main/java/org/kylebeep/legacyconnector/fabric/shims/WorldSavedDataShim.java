package org.kylebeep.legacyconnector.fabric.shims;

import net.minecraft.class_2487;

/**
 * Legacy 1.12.2 {@code WorldSavedData} compatibility shim. The host {@code SavedData} (class_18) has no
 * {@code WorldSavedData(String)} constructor, which 1.12.2 subclasses call through {@code super(name)}.
 * The build maps canonical {@code net/minecraft/world/level/saveddata/SavedData} to this class so legacy
 * saved-data subclasses load; NBT hooks are accepted as no-ops.
 */
public abstract class WorldSavedDataShim {
    private final String name;

    protected WorldSavedDataShim(String name) {
        this.name = name;
    }

    protected WorldSavedDataShim() {
        this.name = null;
    }

    public String getName() {
        return name;
    }

    /** 1.12.2 {@code readFromNBT(NBTTagCompound)}. */
    public void func_76184_a(class_2487 tag) {
    }

    /** 1.12.2 {@code writeToNBT(NBTTagCompound)}. */
    public class_2487 func_189551_b(class_2487 tag) {
        return tag;
    }
}
