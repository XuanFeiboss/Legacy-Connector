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

    /** Forge 1.12.2: a log4j2 logger named after the loading mod ({@code FMLPreInitializationEvent.getModLog()}). */
    public org.apache.logging.log4j.Logger getModLog() {
        String modId = getModMetadata() != null && getModMetadata().getModId() != null && !getModMetadata().getModId().isEmpty() ? getModMetadata().getModId() : "legacyconnector";
        return org.apache.logging.log4j.LogManager.getLogger(modId);
    }
}
