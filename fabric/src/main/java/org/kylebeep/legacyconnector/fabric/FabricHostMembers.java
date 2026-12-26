package org.kylebeep.legacyconnector.fabric;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.kylebeep.legacyconnector.loader.rule.TranslationLayer;

/**
 * Member-name leg of the Fabric translation pipeline: an SRG member id ({@code func_77973_b},
 * {@code field_150901_e}) written by a legacy Forge mod -> the Fabric intermediary member name the game
 * resolves ({@code method_7909}).
 *
 * <p>Two legs, one table each:</p>
 * <ol>
 *   <li>{@code legacyconnector/forward/1.12.2/srg-mojang.tsv} (committed) - SRG id -> Mojang 1.14.4
 *       member name, generated from MCPConfig 1.14.4's {@code joined.tsrg} and Mojang's 1.14.4
 *       {@code client.txt}.</li>
 *   <li>{@code legacyconnector/fabric/host-intermediary-members.tsv} (generated at build time) -
 *       canonical 1.21.1 {@code MojangOwner|MojangName|MojangDescriptor} -> intermediary member name,
 *       generated from Mojang's 1.21.1 {@code client.txt} and Yarn's 1.21.1 merged mappings, then
 *       filtered to the members the host version still has (same intermediary owner, member name and
 *       intermediary descriptor; see {@link FabricHostNames} for the host version the jar was built for).</li>
 * </ol>
 *
 * <p>Known boundary: the first leg yields the 1.14.4 Mojang name. A member Mojang renamed after 1.14.4
 * (a minority) resolves under its old name and so is left untranslated; chaining 1.14.4 -> 1.21.1 member
 * renames is future work, alongside the ~799 1.12.2 classes 1.14.4 no longer has.</p>
 */
public final class FabricHostMembers {
    /** Classpath location of the committed SRG id -> Mojang member-name table. */
    public static final String SRG_RESOURCE = "legacyconnector/forward/1.12.2/srg-mojang.tsv";
    /** Classpath location of the generated canonical owner|name|descriptor -> intermediary table. */
    public static final String INTERMEDIARY_RESOURCE = "legacyconnector/fabric/host-intermediary-members.tsv";

    private final Map<String, String> srgToMojang;
    private final Map<String, String> mojangToIntermediary;
    private final TranslationLayer layer;

    private FabricHostMembers(Map<String, String> srgToMojang, Map<String, String> mojangToIntermediary,
            TranslationLayer layer) {
        this.srgToMojang = srgToMojang;
        this.mojangToIntermediary = mojangToIntermediary;
        this.layer = layer;
    }

    /** Loads both member tables from the classpath. */
    public static FabricHostMembers load(TranslationLayer layer) {
        return new FabricHostMembers(loadTsv(SRG_RESOURCE), loadTsv(INTERMEDIARY_RESOURCE), layer);
    }

    /**
     * The intermediary member name for a member written as {@code owner} {@code name} {@code desc} in
     * {@code sourceVersion}, or null when it should be left as written (not an SRG id, or no mapping).
     */
    public String remapMember(String sourceVersion, String owner, String name, String desc) {
        if (!(name.startsWith("func_") || name.startsWith("field_"))) return null;
        String canonicalOwner = layer.canonical(sourceVersion, owner);
        String mojangName = srgToMojang.get(name + '@' + canonicalOwner);
        if (mojangName == null) mojangName = srgToMojang.get(name);
        if (mojangName == null) return null;
        UnaryOperator<String> canonical = n -> layer.canonical(sourceVersion, n);
        String mojangDesc = ClassFileRemapper.rewriteDescriptor(desc, canonical);
        return mojangToIntermediary.get(canonicalOwner + '|' + mojangName + '|' + mojangDesc);
    }

    /** Number of SRG -> Mojang rows loaded (for the self-check / log). */
    public int srgRows() {
        return srgToMojang.size();
    }

    /** Number of Mojang -> intermediary rows loaded (for the self-check / log). */
    public int intermediaryRows() {
        return mojangToIntermediary.size();
    }

    private static Map<String, String> loadTsv(String resource) {
        Map<String, String> out = new HashMap<>();
        try (InputStream in = FabricHostMembers.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Missing member table " + resource + " on the classpath");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    int tab = line.indexOf('\t');
                    if (tab <= 0 || tab == line.length() - 1) continue;
                    out.put(line.substring(0, tab), line.substring(tab + 1));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Unreadable member table " + resource, e);
        }
        return Map.copyOf(out);
    }
}
