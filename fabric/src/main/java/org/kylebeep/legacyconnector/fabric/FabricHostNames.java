package org.kylebeep.legacyconnector.fabric;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads the host tables the Fabric jar carries, generated when the jar is built for one Minecraft host
 * version ({@code legacyconnector/fabric/host.txt} names that version):
 *
 * <ul>
 *   <li>{@code legacyconnector/fabric/host-intermediary.tsv} - canonical 1.21.1 Mojang class name ->
 *       intermediary class name, one {@code canonical TAB intermediary} per line, {@code #} comments
 *       skipped. Only rows whose intermediary class still exists in the host version are in the table
 *       (intermediary names are the stable identity across versions; a class the host no longer has
 *       falls back to its canonical name);</li>
 *   <li>{@code legacyconnector/fabric/host.txt} - the host Minecraft version the jar was built for
 *       ({@code 1.21.1}, {@code 1.21.11}, ...).</li>
 * </ul>
 */
public final class FabricHostNames {
    /** Classpath location of the generated canonical -> intermediary class table. */
    public static final String RESOURCE = "legacyconnector/fabric/host-intermediary.tsv";
    /** Classpath location of the host Minecraft version string. */
    public static final String HOST_RESOURCE = "legacyconnector/fabric/host.txt";

    private FabricHostNames() {}

    /** The Minecraft version this jar was built as a host for (e.g. {@code 1.21.11}). */
    public static String hostVersion() {
        try (InputStream in = FabricHostNames.class.getClassLoader().getResourceAsStream(HOST_RESOURCE)) {
            if (in == null) throw new IllegalStateException("Missing host version resource " + HOST_RESOURCE + " on the classpath");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            return text.isEmpty() ? "?" : text.lines().findFirst().orElse("?").trim();
        } catch (IOException e) {
            throw new IllegalStateException("Unreadable host version resource " + HOST_RESOURCE, e);
        }
    }

    /** Loads the table from the classpath (the mod jar, or a build directory during the self-check). */
    public static Map<String, String> load() {
        try (InputStream in = FabricHostNames.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Missing Fabric host name table " + RESOURCE + " on the classpath");
            return load(in);
        } catch (IOException e) {
            throw new IllegalStateException("Unreadable Fabric host name table " + RESOURCE, e);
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