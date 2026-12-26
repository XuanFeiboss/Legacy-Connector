package net.minecraftforge.fml.common.event;

import java.io.File;
import net.minecraftforge.fml.common.ModMetadata;

/** Forge 1.12.2 pre-initialization event shim. */
public class FMLPreInitializationEvent extends FMLStateEvent {
    private final File suggestedConfigurationFile;
    private final File sourceFile;

    public FMLPreInitializationEvent(ModMetadata modMetadata, File suggestedConfigurationFile) {
        this(modMetadata, suggestedConfigurationFile, null);
    }

    public FMLPreInitializationEvent(ModMetadata modMetadata, File suggestedConfigurationFile, File sourceFile) {
        super(modMetadata);
        this.suggestedConfigurationFile = suggestedConfigurationFile;
        this.sourceFile = sourceFile;
    }

    public File getSuggestedConfigurationFile() {
        return suggestedConfigurationFile;
    }

    /** The mod jar Forge loaded the mod from (the legacy jar in {@code mods/}, not the remapped copy). */
    public File getSourceFile() {
        return sourceFile;
    }

    /** The {@code config} directory (parent of {@link #getSuggestedConfigurationFile()}), as Forge 1.12.2 exposes it. */
    public File getModConfigurationDirectory() {
        return suggestedConfigurationFile == null ? null : suggestedConfigurationFile.getParentFile();
    }
}
