package org.kylebeep.legacyconnector.loader.rule;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the bundled class-level rule tables (the ones written for the per-version translation passes)
 * into the single rule's vocabulary: rename rows become one {@link Rename} each, rows that point at a
 * layer-owned class ({@code org/kylebeep/legacyconnector/...}) become {@link Sources#redirects() redirects}.
 *
 * <p>Tables read, all from {@code loader/src/main/resources/legacyconnector/}:</p>
 * <ul>
 *   <li>{@code legacy/<v>/notch.txt} - {@code C} rows: notch class -> MCP class of the same version
 *       (1.4.7, 1.5.2, 1.6.4, 1.7.10, 1.12.2);</li>
 *   <li>{@code forward/1.4.7/flat-names.tsv} - 1.4.7 {@code net/minecraft/src/<Name>} -> 1.5.2 packaged name;</li>
 *   <li>{@code forward/<dir>/class-renames.tsv} - legacy forward class renames (1.4.7 / 1.5.2 / 1.6.4 ->
 *       1.7.10; 1.8.9 -> 1.12.2; 1.9.4 -> 1.10.2; 1.10.2 -> 1.11.2; 1.11.2 -> 1.12.2; the shared 1.9-1.10 moves
 *       -> 1.12.2);</li>
 *   <li>{@code forward/<dir>/mc-classes.tsv} - modern neighbour class renames, 1.13.2 -> 1.14.4 -> ... ->
 *       1.21.1 (old, new[, provenance]); rows whose new name is a layer class are redirects.</li>
 * </ul>
 *
 * <p>Not read (they are member-level, not class rules): {@code McpMappings}, {@code SrgMojangTable} and
 * the other SRG/identity member tables, the {@code F} and {@code M} rows of {@code notch.txt}. Not
 * committed yet (generated at build time): {@code NeighbourMappings}' {@code neighbour.tsv},
 * {@code BetaMappings}' {@code official-named.tsv}, {@code SrgJoin1132}'s output - they join the single
 * rule as alias rows when generated.</p>
 */
public final class ClassRuleSources {
    /** Layer-owned classes: a row pointing here is a host redirect (the class's stand-in), not a class rename. */
    public static final String LAYER_ROOT = "org/kylebeep/legacyconnector/";

    private static final String RESOURCES = "legacyconnector/";

    /** One class rename row: {@code fromName} in {@code fromVersion} is the same class as {@code toName} in {@code toVersion}. */
    public record Rename(String fromVersion, String fromName, String toVersion, String toName) {}

    /** Everything the bundled class tables say, normalized. */
    public static final class Sources {
        private final List<Rename> renames = new ArrayList<>();
        private final Map<String, String> redirects = new LinkedHashMap<>();
        private final List<String> missing = new ArrayList<>();

        /** Rename rows, in file order. */
        public List<Rename> renames() {
            return Collections.unmodifiableList(renames);
        }

        /** Alias key ({@code version\tname}) of a row whose target is a layer class -> that layer class. */
        public Map<String, String> redirects() {
            return Collections.unmodifiableMap(redirects);
        }

        /** Resources that were expected but not on the classpath (empty in a normal loader run). */
        public List<String> missing() {
            return Collections.unmodifiableList(missing);
        }
    }

    private ClassRuleSources() {}

    public static Sources loadAll() {
        Sources sources = new Sources();

        // notch class -> MCP class, inside one legacy version (notch.txt C rows, space separated: C notch mcp super interfaces...)
        for (String version : List.of("1.4.7", "1.5.2", "1.6.4", "1.7.10", "1.12.2")) {
            for (String[] cols : rows("legacy/" + version + "/notch.txt", ' ', sources)) {
                if (cols.length >= 3 && "C".equals(cols[0]) && !cols[1].equals(cols[2])) {
                    sources.renames.add(new Rename(version, cols[1], version, cols[2]));
                }
            }
        }

        // 1.4.7 flat names -> 1.5.2 packaged names (outer classes only; a nested class follows its outer one)
        for (String[] cols : rows("forward/1.4.7/flat-names.tsv", '\t', sources)) {
            if (cols.length >= 2) sources.renames.add(new Rename("1.4.7", cols[0], "1.5.2", cols[1]));
        }

        // legacy forward class renames: {directory, from version, to version}
        String[][] legacyRenames = {
                {"1.4.7", "1.4.7", "1.7.10"},
                {"1.5.2", "1.5.2", "1.7.10"},
                {"1.6.4", "1.6.4", "1.7.10"},
                {"1.8.9", "1.8.9", "1.12.2"},
                {"1.9-1.10", "1.9.4", "1.12.2"},
                {"1.9.4", "1.9.4", "1.10.2"},
                {"1.10.2", "1.10.2", "1.11.2"},
                {"1.11.2", "1.11.2", "1.12.2"},
        };
        for (String[] table : legacyRenames) {
            for (String[] cols : rows("forward/" + table[0] + "/class-renames.tsv", '\t', sources)) {
                if (cols.length >= 2) sources.renames.add(new Rename(table[1], cols[0], table[2], cols[1]));
            }
        }

        // modern neighbour class renames: old, new[, provenance]; old is in the directory version, new in the next
        String[][] modernRenames = {
                {"1.12.2", "1.12.2", "1.14.4"},
                {"1.13.2", "1.13.2", "1.14.4"},
                {"1.14.4", "1.14.4", "1.15.2"},
                {"1.15.2", "1.15.2", "1.16.5"},
                {"1.16.5", "1.16.5", "1.17.1"},
                {"1.17.1", "1.17.1", "1.18.2"},
                {"1.18.2", "1.18.2", "1.19.2"},
                {"1.19.2", "1.19.2", "1.20.1"},
                {"1.20.1", "1.20.1", "1.21.1"},
        };
        for (String[] table : modernRenames) {
            for (String[] cols : rows("forward/" + table[0] + "/mc-classes.tsv", '\t', sources)) {
                if (cols.length < 2) continue;
                if (cols[1].startsWith(LAYER_ROOT)) {
                    sources.redirects.put(SingleClassRule.key(table[1], cols[0]), cols[1]);
                } else {
                    // a row with old == new is a name-stability statement: it still links the two versions' aliases
                    sources.renames.add(new Rename(table[1], cols[0], table[2], cols[1]));
                }
            }
        }
        // Additive corrections for legacy classes removed before the generated neighbour table could name them.
        for (String[] cols : rows("forward/1.12.2/mc-classes-extra.tsv", '\t', sources)) {
            if (cols.length < 2) continue;
            if (cols[1].startsWith(LAYER_ROOT)) {
                sources.redirects.put(SingleClassRule.key("1.12.2", cols[0]), cols[1]);
            } else {
                sources.renames.add(new Rename("1.12.2", cols[0], "1.14.4", cols[1]));
            }
        }
        return sources;
    }

    private static List<String[]> rows(String resource, char separator, Sources sources) {
        InputStream in = ClassRuleSources.class.getClassLoader().getResourceAsStream(RESOURCES + resource);
        if (in == null) {
            sources.missing.add(resource);
            return List.of();
        }
        List<String[]> out = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                out.add(separator == '\t' ? line.split("\t") : line.trim().split("\\s+"));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Corrupt rule table legacyconnector/" + resource, e);
        }
        return out;
    }
}