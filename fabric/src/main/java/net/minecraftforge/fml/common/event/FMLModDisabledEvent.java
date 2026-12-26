package net.minecraftforge.fml.common.event;

import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 mod-disabled event shim (Forge delivers it to {@code @Mod} classes whose {@code canBeDeactivated} is set). */
public class FMLModDisabledEvent extends FMLStateEvent {
    public FMLModDisabledEvent(ModMetadata modMetadata) {
        super(modMetadata);
    }
}
