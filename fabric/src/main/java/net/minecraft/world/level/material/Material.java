package net.minecraft.world.level.material;

/**
 * Legacy 1.12.2 {@code Material} compatibility surface (the class was removed after 1.19.3; block states
 * are flattened and fluid states carry the liquid information instead). The translation layer maps 1.12.2
 * {@code net/minecraft/block/material/Material} to this canonical package, and keeps the old SRG constant
 * field names on legacy mod references ({@code field_151586_h} = WATER, {@code field_151587_i} = LAVA,
 * {@code field_151567_E} = PORTAL), so both spellings exist below.
 *
 * <p>{@code LegacyHooks.blockStateMaterial} returns these singletons from the host BlockState's fluid state,
 * so legacy identity comparisons ({@code state.getMaterial() == Material.WATER}) keep working.</p>
 */
public final class Material {
    /** 1.12.2 Material.WATER (srg field_151586_h). */
    public static final Material WATER = new Material("water", true);
    /** 1.12.2 Material.LAVA (srg field_151587_i). */
    public static final Material LAVA = new Material("lava", true);
    /** 1.12.2 Material.PORTAL (srg field_151567_E). */
    public static final Material PORTAL = new Material("portal", false);
    /** Generic liquid fallback for a non-water, non-lava fluid state. */
    public static final Material LIQUID = new Material("liquid", true);
    /** Generic non-liquid fallback for solid block states. */
    public static final Material STONE = new Material("stone", false);
    /** Generic air fallback. */
    public static final Material AIR = new Material("air", false);

    // SRG-named aliases kept because legacy mod bytecode references the constants by SRG id.
    public static final Material field_151586_h = WATER;
    public static final Material field_151587_i = LAVA;
    public static final Material field_151567_E = PORTAL;

    private final String name;
    private final boolean liquid;

    private Material(String name, boolean liquid) {
        this.name = name;
        this.liquid = liquid;
    }

    public boolean isLiquid() {
        return liquid;
    }

    public boolean isSolid() {
        return !liquid && this != AIR;
    }

    public boolean blocksMovement() {
        return isSolid();
    }

    public String name() {
        return name;
    }

    @Override
    public String toString() {
        return name;
    }
}