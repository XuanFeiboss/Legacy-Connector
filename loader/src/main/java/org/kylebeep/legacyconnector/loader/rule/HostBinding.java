package org.kylebeep.legacyconnector.loader.rule;

import java.util.Map;
import org.kylebeep.legacyconnector.loader.LegacyVersion;

/**
 * The second leg of the translation layer: the canonical class name -> the name the running mod loader
 * (the host) resolves. One implementation per host; the rule itself is host-independent.
 *
 * <p>{@link #neoForge1211(Redirects)} is the binding for the NeoForge 1.21.1 host (the only backend there
 * is today). A host on 1.21.2 or later implements the same interface with its own name space and
 * neighbour rows; a legacy-version host (1.7.10 hosting a 1.12.2 mod, the backwards direction) is the
 * same interface again, mapped onto the native Forge names of that version.</p>
 */
@FunctionalInterface
public interface HostBinding {
    /**
     * The name the running mod loader resolves for a class of a mod compiled for {@code sourceVersion}.
     *
     * @param sourceVersion the mod's source version (e.g. {@code "1.12.2"})
     * @param writtenName   the class internal name as the mod writes it (the alias that was looked up)
     * @param canonical     the canonical name from the single rule; {@code writtenName} itself when no row names it
     * @param identity      the identity of {@code canonical}, or null when no rule row names the written class
     */
    String loaderName(String sourceVersion, String writtenName, String canonical, SingleClassRule.Identity identity);

    /**
     * Redirect rows resolved at load: rows of the neighbour class tables that point into a layer-owned class
     * ({@code org/kylebeep/legacyconnector/...}, the in-place {@code migrate} stand-ins). They are not class
     * renames: the source class keeps its name and the layer serves it through the stand-in.
     *
     * @param byAliasKey   {@code version\tname} of a row whose old name no rule row else names -> stand-in
     * @param byCanonical  canonical name of a row whose old name is a known alias -> stand-in
     */
    record Redirects(Map<String, String> byAliasKey, Map<String, String> byCanonical) {}

    /**
     * The NeoForge 1.21.1 binding. In order:
     * <ol>
     *   <li>a redirect from the neighbour tables into a layer-owned class -> that class (already a loader name);</li>
     *   <li>a class of the single rule with a modern-era alias -> the canonical name itself: 1.13.2+ names are
     *       Mojang names and are what NeoForge 1.21.1 runs with (no relocation);</li>
     *   <li>a class of the single rule that only legacy-era aliases name -> its family's shim slot:
     *       {@code <link prefix of the source version> + <the class's name in the family version>} (1.6.4's
     *       {@code net/minecraft/util/Icon} is {@code net/minecraft/util/IIcon} in the 1.7.10 family ->
     *       {@code legacyconnector/v1_7_10/net/minecraft/util/IIcon});</li>
     *   <li>a class no rule row names (it is its own canonical name): the relocated roots (Minecraft, Forge,
     *       FML, bridged library packages, LWJGL 2 ...) of a <em>legacy</em> source -> the source's link prefix
     *       + name; anything else (the mod's own classes, libraries, a modern-era source's classes) -> the
     *       name itself.</li>
     * </ol>
     */
    static HostBinding neoForge1211(Redirects redirects) {
        Map<String, String> byAlias = Map.copyOf(redirects.byAliasKey());
        Map<String, String> byCanonical = Map.copyOf(redirects.byCanonical());
        return (sourceVersion, writtenName, canonical, identity) -> {
            String redirect = byAlias.get(sourceVersion + '\t' + writtenName);
            if (redirect != null) return redirect;
            if (identity != null) {
                redirect = byCanonical.get(identity.canonical());
                if (redirect != null) return redirect;
                if (identity.modernEra()) return identity.canonical();
                LegacyVersion source = legacyVersion(sourceVersion);
                if (source == null) return identity.canonical();
                String name = identity.aliasAt(source.family().id());
                if (name == null) name = identity.canonical();
                return source.linkPrefix() + name;
            }
            if (!RuleVersions.isModernEra(sourceVersion) && LegacyVersion.isRelocatedRoot(canonical)) {
                LegacyVersion source = legacyVersion(sourceVersion);
                if (source != null) return source.linkPrefix() + canonical;
            }
            return canonical;
        };
    }

    /**
     * The Fabric binding. In order:
     * <ol>
     *   <li>a canonical class the given table knows -> its intermediary name (the name space Fabric runs
     *       production mods in; e.g. {@code net/minecraft/world/level/block/Block} ->
     *       {@code net/minecraft/class_2248}); the table is the canonical 1.21.1 Mojang -> intermediary
     *       class table for the Fabric host version the jar was built for (intermediary names are the
     *       stable identity across Minecraft versions, so one table shape serves 1.21.1, 1.21.11, ...;
     *       the build keeps only rows whose intermediary class still exists in that host version);</li>
     *   <li>anything else (a mod's own classes, libraries, a class the host no longer has) -> the
     *       canonical name itself.</li>
     * </ol>
     *
     * <p>Fabric has no legacy shim slots in this slice: a legacy-era-only class (one the NeoForge binding
     * would send to {@code legacyconnector/<family>/...}) stays at its canonical name here until the Fabric
     * runtime is ported.</p>
     */
    static HostBinding fabric(Map<String, String> intermediaryByCanonical) {
        Map<String, String> byCanonical = Map.copyOf(intermediaryByCanonical);
        return (sourceVersion, writtenName, canonical, identity) -> byCanonical.getOrDefault(canonical, canonical);
    }

    /** The Fabric 1.21.1 binding: the Fabric binding with the 1.21.1 host table (same as {@link #fabric}). */
    static HostBinding fabric1211(Map<String, String> intermediaryByCanonical) {
        return fabric(intermediaryByCanonical);
    }

    /** The LegacyVersion of a version id ({@code 1.7.10}, {@code b1.7.3}) or of a Minecraft version string, else null. */
    private static LegacyVersion legacyVersion(String version) {
        for (LegacyVersion candidate : LegacyVersion.values()) {
            if (candidate.id().equals(version)) return candidate;
        }
        return LegacyVersion.fromMinecraftVersion(version);
    }
}