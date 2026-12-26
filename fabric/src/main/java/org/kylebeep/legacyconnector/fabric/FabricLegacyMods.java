package org.kylebeep.legacyconnector.fabric;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import net.fabricmc.loader.impl.launch.FabricLauncher;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import org.kylebeep.legacyconnector.loader.rule.RuleVersions;
import org.kylebeep.legacyconnector.loader.rule.TranslationLayer;

/**
 * The Fabric side of the translation pipeline, run at preLaunch after the layer is built:
 * finds legacy Forge mod jars in {@code mods/}, rewrites their class references through the single class
 * rule (source version -> canonical 1.21.1 name -> Fabric intermediary name), writes a remapped jar into
 * {@code .legacyconnector-fabric/remapped/} and hangs that jar on Fabric Loader's game classpath (Knot).
 *
 * <p>The rewrite covers class names (single rule), member names (SRG -> canonical 1.21.1 -> host intermediary),
 * the class's own descriptors and redirected constructor calls ({@code new ResourceLocation(...)} -> host static
 * factories, including branched arguments). The Forge 1.12.2 API surface is the {@code net.minecraftforge.*}
 * shim of this jar.</p>
 */
public final class FabricLegacyMods {
    /** Log prefix. */
    public static final String PREFIX = "[legacyconnector-fabric]";
    /** Where remapped jars are written, relative to the game directory. */
    public static final String REMAP_DIR = ".legacyconnector-fabric/remapped";
    /** Optional resource in a legacy jar listing {@code className#staticNoArgMethod} lines to call after game init. */
    public static final String PROBE_RESOURCE = "META-INF/legacyconnector/probe.txt";

    private static final Pattern MCVERSION = Pattern.compile("\"mcversion\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MODID = Pattern.compile("\"modid\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern NAME = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern VERSION = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");

    /** A Forge mod jar found in {@code mods/}: its mcmod.info header and the Minecraft version it was built for. */
    public record LegacyMod(Path jar, String modId, String name, String version, String sourceVersion) {}

    /** A legacy mod whose classes were remapped and whose jar was added to the game classpath. */
    public record Served(LegacyMod mod, Path remappedJar, int classes, int changedClasses) {}

    private static final List<Served> SERVED = new ArrayList<>();

    private FabricLegacyMods() {}

    /** Legacy mods served this launch. */
    public static synchronized List<Served> served() {
        return List.copyOf(SERVED);
    }

    /** Remaps and serves every legacy Forge mod jar in {@code gameDir/mods}. Called once, at preLaunch. */
    public static synchronized List<Served> serveAll(Path gameDir, TranslationLayer layer) {
        SERVED.clear();
        FabricHostMembers members = FabricHostMembers.load(layer);
        log("member translation: " + members.srgRows() + " SRG -> canonical rows, "
                + members.intermediaryRows() + " canonical -> intermediary rows, "
                + members.supersRows() + " canonical class hierarchy rows");
        Path modsDir = gameDir.resolve("mods");
        List<LegacyMod> mods = discover(modsDir);
        if (mods.isEmpty()) {
            log("no legacy Forge mod jar (mcmod.info) in " + modsDir);
            return List.of();
        }
        FabricLauncher launcher = FabricLauncherBase.getLauncher();
        ClassLoader target = launcher != null ? launcher.getTargetClassLoader() : null;
        Path outDir = gameDir.resolve(REMAP_DIR);
        for (LegacyMod mod : mods) {
            if (RuleVersions.rank(mod.sourceVersion()) < 0) {
                log("skip " + mod.jar().getFileName() + ": mcversion '" + mod.sourceVersion() + "' is not a version the single rule knows");
                continue;
            }
            try {
                String base = mod.jar().getFileName().toString().replaceFirst("(?i)\\.jar$", "");
                Path out = outDir.resolve(base + "-" + mod.sourceVersion() + "-remapped.jar");
                Served served = remap(mod, out, layer, members);
                boolean hooked = false;
                if (launcher != null) {
                    launcher.addToClassPath(out);
                    if (target != null) hooked = addUrl(target, out.toUri().toURL());
                }
                SERVED.add(served);
                log("served " + mod.modId() + " (" + mod.jar().getFileName() + ", mcversion " + mod.sourceVersion() + "): "
                        + served.changedClasses() + "/" + served.classes() + " classes remapped -> " + out.getFileName()
                        + (hooked ? " [on Knot classpath]" : " [WARN: Knot URL hook not found]"));
            } catch (Exception e) {
                log("failed to serve " + mod.jar().getFileName() + ": " + e);
            }
        }
        return served();
    }

    /** Lists the legacy Forge mod jars in {@code modsDir} (jars with {@code mcmod.info}, no {@code fabric.mod.json}). */
    public static List<LegacyMod> discover(Path modsDir) {
        List<LegacyMod> out = new ArrayList<>();
        if (!Files.isDirectory(modsDir)) return out;
        List<Path> jars;
        try (Stream<Path> listing = Files.list(modsDir)) {
            jars = listing.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar")).sorted(Comparator.naturalOrder()).toList();
        } catch (IOException e) {
            log("cannot list " + modsDir + ": " + e);
            return out;
        }
        for (Path jar : jars) {
            LegacyMod mod = readLegacyMod(jar);
            if (mod != null) out.add(mod);
        }
        return out;
    }

    private static LegacyMod readLegacyMod(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            if (zip.getEntry("fabric.mod.json") != null) return null;
            ZipEntry info = zip.getEntry("mcmod.info");
            if (info == null) return null;
            String text;
            try (InputStream in = zip.getInputStream(info)) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            String mcversion = group(MCVERSION, text);
            if (mcversion == null) return null;
            return new LegacyMod(jar, orDefault(group(MODID, text), jar.getFileName().toString()), orDefault(group(NAME, text), ""),
                    orDefault(group(VERSION, text), "?"), normalizeMcVersion(mcversion));
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * mcmod.info {@code mcversion} of many 1.12-era mods names the minor line rather than a release the
     * single rule ranks ({@code "1.12"} in AI Improvements for 1.12.2, {@code "1.8"} for 1.8.9, ...).
     * A version the rule does not rank maps to the newest ranked release of its line ({@code 1.12} ->
     * {@code 1.12.2}); everything else is returned trimmed as written (unknown versions are still skipped
     * by the caller).
     */
    static String normalizeMcVersion(String mcversion) {
        String version = mcversion.trim();
        if (RuleVersions.rank(version) >= 0) return version;
        String best = null;
        for (String candidate : RuleVersions.order()) {
            if (candidate.startsWith(version + ".") && (best == null || RuleVersions.rank(candidate) > RuleVersions.rank(best))) {
                best = candidate;
            }
        }
        return best != null ? best : version;
    }

    private static Served remap(LegacyMod mod, Path outJar, TranslationLayer layer, FabricHostMembers members) throws IOException {
        Files.createDirectories(outJar.getParent());
        int classes = 0;
        int changed = 0;
        java.util.function.UnaryOperator<String> classMapper = name -> layer.translate(mod.sourceVersion(), name);
        ClassFileRemapper.ConstructorRedirect redirects = constructorRedirects(classMapper);
        ClassFileRemapper.FieldGetterRedirect fieldGetters = (owner, name, desc) -> members.remapFieldGetter(mod.sourceVersion(), owner, name, desc);
        try (ZipFile in = new ZipFile(mod.jar().toFile()); ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(outJar))) {
            Enumeration<? extends ZipEntry> entries = in.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                byte[] data;
                try (InputStream stream = in.getInputStream(entry)) {
                    data = stream.readAllBytes();
                }
                if (entry.getName().endsWith(".class")) {
                    classes++;
                    String ownName = entry.getName().substring(0, entry.getName().length() - ".class".length());
                    byte[] remapped = ClassFileRemapper.remap(data, classMapper, memberMapperFor(mod, members, ownName, data), redirects,
                            fieldGetters, overrideRenamer(mod, members, data));
                    if (remapped != data) {
                        changed++;
                        data = remapped;
                    }
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(data);
                out.closeEntry();
            }
        }
        return new Served(mod, outJar, classes, changed);
    }

    /**
     * Member mapper of one legacy class. References owned by Minecraft classes go through the host member
     * table (SRG -> canonical -> intermediary, walking the canonical superclass chain). References owned by
     * the legacy class itself are either methods it declares (kept as written: they are the class's own
     * code, not a host member) or members it inherits from its Minecraft superclass and reads through its
     * own name ({@code FixedEntityLookHelper.field_75659_a} is the protected {@code entity} field of
     * {@code EntityLookHelper}); those resolve from the canonical form of the superclass.
     */
    private static ClassFileRemapper.MemberMapper memberMapperFor(LegacyMod mod, FabricHostMembers members, String ownName, byte[] data) {
        String superName = ClassFileRemapper.superName(data);
        java.util.Set<String> declared = ClassFileRemapper.declaredMethodNames(data);
        ClassFileRemapper.OwnMethodRenamer renamer = overrideRenamer(mod, members, data);
        return (owner, name, desc) -> {
            if (owner.equals(ownName)) {
                String overridden = renamer.map(name, desc, 0);
                if (overridden != null) return overridden;
                if (name.startsWith("func_") && declared.contains(name)) return null;
                return members.remapInheritedMember(mod.sourceVersion(), superName, name, desc);
            }
            return members.remapMember(mod.sourceVersion(), owner, name, desc);
        };
    }

    /**
     * A method the legacy class declares under an SRG name that overrides a method of its Minecraft
     * superclass ({@code FixedEntityLookHelper.func_75649_a()V} overrides {@code EntityLookHelper.tick()}).
     * To be an override on the host the declaration itself must take the host name, and self-references
     * through the class's own name must follow it; static and private methods are never overrides.
     */
    private static ClassFileRemapper.OwnMethodRenamer overrideRenamer(LegacyMod mod, FabricHostMembers members, byte[] data) {
        String superName = ClassFileRemapper.superName(data);
        if (superName == null) return null;
        return (name, desc, access) -> {
            if (!name.startsWith("func_") || (access & 0x000a) != 0) return null; // static (0x8) / private (0x2)
            return members.remapInheritedMember(mod.sourceVersion(), superName, name, desc);
        };
    }

    /**
     * 1.12.2 constructor calls whose constructor no longer exists on the Fabric host. Minecraft 1.21 made
     * {@code ResourceLocation}'s constructors private and creates ids through static factories (intermediary
     * names stable across 1.21.1 and 1.21.11): {@code method_60655} = Mojang {@code fromNamespaceAndPath(ns, path)},
     * {@code method_60654} = Mojang {@code parse("ns:path")}. A 1.12.2 mod's {@code new ResourceLocation(...)} is
     * rewritten to the matching factory (the remapper nops the {@code new}/{@code dup} and calls it with
     * {@code invokestatic}). Only applied when ResourceLocation resolves to an intermediary {@code class_*} name.
     */
    private static ClassFileRemapper.ConstructorRedirect constructorRedirects(java.util.function.UnaryOperator<String> classMapper) {
        String id = classMapper.apply("net/minecraft/util/ResourceLocation");
        if (id == null || !id.startsWith("net/minecraft/class_")) return null;
        return (owner, desc) -> {
            if (!owner.equals("net/minecraft/util/ResourceLocation")) return null;
            if (desc.equals("(Ljava/lang/String;Ljava/lang/String;)V")) {
                return new String[]{"method_60655", "(Ljava/lang/String;Ljava/lang/String;)L" + id + ";"};
            }
            if (desc.equals("(Ljava/lang/String;)V")) {
                return new String[]{"method_60654", "(Ljava/lang/String;)L" + id + ";"};
            }
            return null;
        };
    }

    /** Appends a URL to Knot's dynamic URL loader ({@code KnotClassLoader.addUrlFwd}) so the game loader can load from it. */
    private static boolean addUrl(ClassLoader loader, URL url) {
        for (Class<?> type = loader.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod("addUrlFwd", URL.class);
                method.setAccessible(true);
                method.invoke(loader, url);
                return true;
            } catch (NoSuchMethodException e) {
                // keep looking in the superclass
            } catch (ReflectiveOperationException | RuntimeException e) {
                log("Knot URL hook failed: " + e);
                return false;
            }
        }
        return false;
    }

    private static String group(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String orDefault(String value, String fallback) {
        return value == null ? fallback : value;
    }

    static void log(String message) {
        System.out.println(PREFIX + " " + message);
    }
}