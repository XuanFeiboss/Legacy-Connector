package org.kylebeep.legacyconnector.loader.rule;

import java.util.List;

/**
 * The version order the single class rule ranks aliases by, oldest first.
 *
 * <p>Every version the universal matrix names is listed here: the 23 legacy source versions of {@link
 * org.kylebeep.legacyconnector.loader.LegacyVersion} and the modern NeoForge hosts up to 26.3. A version
 * absent from the order has rank -1: its aliases still join their identity, they just never win the
 * canonical-name choice (the newest known alias does).</p>
 */
public final class RuleVersions {
    /** First version whose class names are Mojang (official) names. Aliases from here on are modern-era. */
    public static final String MODERN_ERA = "1.13.2";

    private static final List<String> ORDER = List.of(
            "b1.7.3", "1.0", "1.1", "1.2.5", "1.3.2", "1.4.7", "1.5.2", "1.6.4", "1.7.2", "1.7.10",
            "1.8.9", "1.9", "1.9.4", "1.10.2", "1.11.2", "1.12.2", "1.13.2", "1.14.4", "1.15.2", "1.16.5",
            "1.17.1", "1.18.2", "1.19.2", "1.20.1", "1.21.1", "1.21.2", "1.21.3", "1.21.4", "1.21.5", "1.21.6",
            "1.21.7", "1.21.8", "1.21.9", "1.21.10", "1.21.11", "26.1", "26.2", "26.3");

    private static final int MODERN_RANK = ORDER.indexOf(MODERN_ERA);

    private RuleVersions() {}

    /** All versions, oldest first (immutable). */
    public static List<String> order() {
        return ORDER;
    }

    /** Index in the order, or -1 when the version is not one the rule knows. */
    public static int rank(String version) {
        return ORDER.indexOf(version);
    }

    /** True when classes of {@code version} are named in the Mojang era (1.13.2 and later). */
    public static boolean isModernEra(String version) {
        int rank = rank(version);
        return rank >= 0 && rank >= MODERN_RANK;
    }
}