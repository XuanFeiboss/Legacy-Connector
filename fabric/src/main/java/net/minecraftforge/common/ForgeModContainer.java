package net.minecraftforge.common;

/**
 * Forge 1.12.2 {@code ForgeModContainer} shim: the static switches legacy mods read or flip directly
 * ({@code ForgeModContainer.forgeCloudsEnabled = false}, {@code ForgeModContainer.zombieBabyChance}).
 * Values follow Forge 1.12.2 defaults; the switches are plain fields here — the Fabric host has no
 * Forge cloud/zombie code paths to steer.
 */
public class ForgeModContainer {
    /** Forge clouds (default true). */
    public static boolean forgeCloudsEnabled = true;
    /** Chance a zombie spawns as a baby (Forge default 0.05). */
    public static float zombieBabyChance = 0.05F;
    /** Allows items to register emissive light (Forge default true). */
    public static boolean allowEmissiveItems = true;
    /** Full bounding box ladders (Forge default false). */
    public static boolean fullBoundingBoxLadders = false;
    /** Forge light pipeline toggle (Forge default true). */
    public static boolean forgeLightPipelineEnabled = true;
    /** Version check toggle (Forge default true). */
    public static boolean disableVersionCheck = false;
}