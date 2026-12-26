package net.minecraftforge.common;

/**
 * Forge 1.12.2 {@code ForgeVersion} shim: the version constants a legacy mod compares against
 * ({@code ForgeVersion.mcVersion}, {@code ForgeVersion.majorVersion}). Reports the last 1.12.2 Forge
 * (14.23.5.2859), the Forge line whose API this shim presents.
 */
public final class ForgeVersion {
    public static final String mcVersion = "1.12.2";
    public static final String majorVersion = "14";
    public static final String minorVersion = "23";
    public static final String revisionVersion = "5";
    public static final String buildVersion = "2859";
    public static final String version = majorVersion + "." + minorVersion + "." + revisionVersion + "." + buildVersion;

    private ForgeVersion() {}

    /** The full Forge version, {@code 14.23.5.2859}. */
    public static String getVersion() {
        return version;
    }
}