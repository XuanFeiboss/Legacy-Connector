package net.minecraftforge.fml.common.event;

import java.io.File;
import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 pre-initialization event shim. */
public class FMLPreInitializationEvent extends FMLStateEvent {
    private final File suggestedConfigurationFile;

    public FMLPreInitializationEvent(ModMetadata modMetadata, File suggestedConfigurationFile) {
        super(modMetadata);
        this.suggestedConfigurationFile = suggestedConfigurationFile;
    }

    public File getSuggestedConfigurationFile() {
        return suggestedConfigurationFile;
    }
}
