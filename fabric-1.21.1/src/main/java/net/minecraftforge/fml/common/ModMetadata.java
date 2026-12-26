package net.minecraftforge.fml.common;

/** Forge 1.12.2 {@code ModMetadata} shim: the descriptor fields the host fills from {@code @Mod}. */
public class ModMetadata {
    private String modId = "";
    private String name = "";
    private String version = "";
    private String description = "";

    public String getModId() {
        return modId;
    }

    public void setModId(String modId) {
        this.modId = modId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}
