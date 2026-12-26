package org.kylebeep.legacyconnector.fabric;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads the 1.21.1 Mojang -> intermediary class table that the Fabric jar carries
 * ({@code legacyconnector/fabric/1.21.1-intermediary.tsv}, generated when the jar is built, one
 * {@code mojangInternalName TAB intermediaryInternalName} per line, {@code #} comments skipped).
 */
public final class Fabric1211Names {
    /** Classpath location of the generated table. */
    public static final String RESOURCE = "legacyconnector/fabric/1.21.1-intermediary.tsv";

    private Fabric1211Names() {}

    /** Loads the table from the classpath (the mod jar, or a build directory during the self-check). */
    public static Map<String, String> load() {
        try (InputStream in = Fabric1211Names.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Missing Fabric 1.21.1 name table " + RESOURCE + " on the classpath");
            return load(in);
        } catch (IOException e) {
            throw new IllegalStateException("Unreadable Fabric 1.21.1 name table " + RESOURCE, e);
        }
    }

    /** Parses an open table stream into a map (insertion ordered, then copied). */
    public static Map<String, String> load(InputStream in) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0 || tab == line.length() - 1) continue;
                out.put(line.substring(0, tab), line.substring(tab + 1));
            }
        }
        return Map.copyOf(out);
    }
}