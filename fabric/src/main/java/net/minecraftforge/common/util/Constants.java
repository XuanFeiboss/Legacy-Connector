package net.minecraftforge.common.util;

/**
 * Forge 1.12.2 {@code Constants} shim: the NBT type tags mods reference as
 * {@code Constants.NBT.TAG_COMPOUND} and friends (standard NBT ids, identical in every Minecraft
 * version). Only the stable, value-certain groups are here; {@code WorldEvents} / {@code BlockFlags}
 * are left out rather than guessed.
 */
public class Constants {
    public static class NBT {
        public static final byte TAG_END = 0;
        public static final byte TAG_BYTE = 1;
        public static final byte TAG_SHORT = 2;
        public static final byte TAG_INT = 3;
        public static final byte TAG_LONG = 4;
        public static final byte TAG_FLOAT = 5;
        public static final byte TAG_DOUBLE = 6;
        public static final byte TAG_BYTE_ARRAY = 7;
        public static final byte TAG_STRING = 8;
        public static final byte TAG_LIST = 9;
        public static final byte TAG_COMPOUND = 10;
        public static final byte TAG_INT_ARRAY = 11;
        public static final byte TAG_LONG_ARRAY = 12;

        /** Forge's nesting limit for NBT paths ({@code Constants.NBT.MAX_NBT_DEPTH}). */
        public static final int MAX_NBT_DEPTH = 512;
    }
}