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

import net.fabricmc.loader.api.FabricLoader;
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
    private static final Pattern MANIFEST_VERSION = Pattern.compile("(?m)^Implementation-Version:\\s*([^\\r\\n]+)");
    private static final Pattern PACK_FORMAT = Pattern.compile("\"pack_format\"\\s*:\\s*(\\d+)");
    private static final Pattern VERSION_PREFIX = Pattern.compile("^(\\d+\\.\\d+(?:\\.\\d+)?)(?:[-_+]|$)");
    /** pack.mcmeta pack_format of the mcmod.info era (only used when mcmod.info has no usable mcversion). */
    private static final java.util.Map<String, String> PACK_FORMAT_MC = java.util.Map.of("1", "1.8.9", "2", "1.11.2", "3", "1.12.2");
    /** mcmod.info exists only on Forge up to 1.12.2; a jar that omits mcversion (or leaves a Gradle placeholder) is assumed 1.12.2. */
    private static final String MCMOD_INFO_ERA = "1.12.2";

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
            String text = readEntry(zip, info);
            String manifest = zip.getEntry("META-INF/MANIFEST.MF") != null ? readEntry(zip, zip.getEntry("META-INF/MANIFEST.MF")) : "";
            ZipEntry pack = zip.getEntry("pack.mcmeta");
            String packText = pack != null ? readEntry(zip, pack) : "";
            String manifestVersion = group(MANIFEST_VERSION, manifest);
            String rawMc = group(MCVERSION, text);
            String mcversion;
            if (rawMc != null && !isPlaceholder(rawMc)) {
                mcversion = normalizeMcVersion(rawMc);
            } else if (rawMc != null) {
                // Unresolved Gradle placeholder ("${mcversion}"): the jar manifest often carries the mod
                // version ("1.1.0"), not a Minecraft version, so a placeholder mcmod.info means 1.12.2.
                mcversion = MCMOD_INFO_ERA;
                log("mcmod.info of " + jar.getFileName() + " has mcversion '" + rawMc + "'; using " + mcversion);
            } else {
                // mcmod.info without mcversion (AttributeFix): Forge only read mcmod.info up to 1.12.2, so try the
                // jar manifest ("Implementation-Version: 1.12.2-1.0.0") and pack.mcmeta before assuming 1.12.2.
                String guess = guessMcVersion(manifestVersion, packText);
                mcversion = guess != null ? guess : MCMOD_INFO_ERA;
                log("mcmod.info of " + jar.getFileName() + " has mcversion (missing); using " + mcversion);
            }
            String version = group(VERSION, text);
            if (version == null || isPlaceholder(version)) version = manifestVersion != null ? manifestVersion.trim() : "?";
            return new LegacyMod(jar, orDefault(group(MODID, text), jar.getFileName().toString()), orDefault(group(NAME, text), ""),
                    version, mcversion);
        } catch (IOException e) {
            return null;
        }
    }

    private static String readEntry(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** True for an unresolved build placeholder such as ${mcversion}, @MCVERSION@ or %mcversion%. */
    static boolean isPlaceholder(String value) {
        return value.indexOf('$') >= 0 || value.indexOf('@') >= 0 || value.indexOf('%') >= 0;
    }

    /** Minecraft version guessed from the jar manifest ("1.12.2-1.0.0") or pack.mcmeta pack_format, or null. */
    static String guessMcVersion(String manifestVersion, String packText) {
        if (manifestVersion != null) {
            Matcher matcher = VERSION_PREFIX.matcher(manifestVersion.trim());
            if (matcher.find() && RuleVersions.rank(matcher.group(1)) >= 0) return matcher.group(1);
        }
        if (packText != null) {
            String format = group(PACK_FORMAT, packText);
            if (format != null && PACK_FORMAT_MC.containsKey(format)) return PACK_FORMAT_MC.get(format);
        }
        return null;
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
        java.util.function.UnaryOperator<String> rawClassMapper = name -> layer.translate(mod.sourceVersion(), name);
        java.util.function.UnaryOperator<String> classMapper = name -> {
            String mapped = rawClassMapper.apply(name);
            // 1.21.11 removed DirectionProperty (folded into EnumProperty<Direction>); 1.21.1 still has class_2753.
            if ("net/minecraft/world/level/block/state/properties/DirectionProperty".equals(mapped)) {
                String enumProperty = rawClassMapper.apply("net/minecraft/world/level/block/state/properties/EnumProperty");
                if (enumProperty != null && enumProperty.startsWith("net/minecraft/class_")) return enumProperty;
            }
            return mapped;
        };
        // 1.12.2 Forge classes extend IForgeRegistryEntry.Impl; host Minecraft classes do not, so a mod helper
        // method taking an Impl parameter (e.g. EnchantmentDescriptions' TooltipHandler.getModName) fails
        // verification when a host Enchantment is passed. Descriptor occurrences are erased to Object while
        // raw class references (extends/shim calls) still map to the IForgeRegistryEntry.Impl shim.
        java.util.function.UnaryOperator<String> descriptorMapper = name -> {
            String mapped = classMapper.apply(name);
            // Host Minecraft classes never implement the Forge registry-entry interface. Wildcard signatures
            // in legacy bytecode (`IForgeRegistry.register(IForgeRegistryEntry)`, `setRegistryName ->
            // IForgeRegistryEntry`) are erased to Object so host-typed arguments verify against the shim.
            if ("net/minecraftforge/registries/IForgeRegistryEntry$Impl".equals(mapped)
                    || "net/minecraftforge/registries/IForgeRegistryEntry".equals(mapped)) {
                return "java/lang/Object";
            }
            return mapped;
        };
        ClassFileRemapper.ConstructorRedirect redirects = constructorRedirects(classMapper);
        try (ZipFile in = new ZipFile(mod.jar().toFile()); ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(outJar))) {
            Enumeration<? extends ZipEntry> entries = in.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                // Jars signed by the author carry META-INF/*.SF / *.RSA digest files. The remapper changes class
                // bytes, so keeping them makes the JVM reject every rewritten class with SHA-256 digest error.
                // Dropping the signature files disables jar verification for the copy (the original jar is untouched).
                if (isSignatureEntry(entry.getName())) continue;
                byte[] data;
                try (InputStream stream = in.getInputStream(entry)) {
                    data = stream.readAllBytes();
                }
                if (entry.getName().endsWith(".class")) {
                    classes++;
                    String ownName = entry.getName().substring(0, entry.getName().length() - ".class".length());
                    // Members the mod class reads/writes through its own name because it inherits them from a
                    // Minecraft superclass (EntityXPOrbBig.motionX, FixedEntityLookHelper.field_75655_d) resolve
                    // against that superclass when the direct owner lookup misses.
                    String superName = ClassFileRemapper.superName(data);
                    ClassFileRemapper.FieldGetterRedirect fieldGetters = (owner, name, desc) -> {
                        String[] g = members.remapFieldGetter(mod.sourceVersion(), owner, name, desc);
                        if (g == null && owner.equals(ownName)) {
                            g = members.remapFieldGetter(mod.sourceVersion(), superName, name, desc);
                        }
                        return g;
                    };
                    ClassFileRemapper.HookRedirect hooks = (kind, owner, name, desc) -> {
                        String[] h = members.hook(mod.sourceVersion(), kind, owner, name, desc);
                        if (h == null && owner.equals(ownName)) {
                            h = members.hook(mod.sourceVersion(), kind, superName, name, desc);
                        }
                        return h;
                    };
                    // A legacy subclass whose direct superclass is MobEffect (1.12.2 `super(boolean, int)`)
                    // extends the shim instead, which offers that constructor while extending the host class.
                    java.util.function.UnaryOperator<String> superclassRedirect = name -> {
                        String mapped = classMapper.apply(name);
                        if ("net/minecraft/class_1291".equals(mapped)) {
                            return "org/kylebeep/legacyconnector/fabric/shims/MobEffectLegacyCtorShim";
                        }
                        if ("net/minecraft/class_1792".equals(mapped)) {
                            return "org/kylebeep/legacyconnector/fabric/shims/ItemLegacyCtorShim";
                        }
                        if ("net/minecraft/class_2358".equals(mapped)) {
                            return "org/kylebeep/legacyconnector/fabric/shims/FireBlockLegacyCtorShim";
                        }
                        if ("net/minecraft/class_1787".equals(mapped)) {
                            return "org/kylebeep/legacyconnector/fabric/shims/FishingRodItemLegacyCtorShim";
                        }
                        return null;
                    };
                    byte[] remapped = ClassFileRemapper.remap(data, classMapper, descriptorMapper, memberMapperFor(mod, members, ownName, data), redirects,
                            fieldGetters, overrideRenamer(mod, members, data), hooks, superclassRedirect);
                    if (remapped != data) {
                        changed++;
                        data = remapped;
                    }
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(data);
                out.closeEntry();
            }
            // Dedicated server hosts do not ship the client classes a legacy mod's client-only handlers/types
            // mention. Empty placeholder classes let those mod classes load and verify; the client paths are
            // never entered on a server. On a real client the host jar already provides them, so no stubs.
            if (FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.SERVER) {
                java.util.Set<String> clientStubs = clientOnlyHostStubs();
                java.util.Map<String, java.util.List<String>> stubSupertypes = members.clientStubSupertypes(clientStubs);
                for (String internal : clientStubs) {
                    java.util.List<String> supertypes = stubSupertypes.getOrDefault(internal, java.util.List.of());
                    String superClass = null;
                    java.util.List<String> interfaces = new java.util.ArrayList<>();
                    for (String candidate : supertypes) {
                        if (clientStubs.contains(candidate)) {
                            if (superClass == null) superClass = candidate;
                            continue;
                        }
                        Boolean iface = hostIsInterface(candidate);
                        if (Boolean.TRUE.equals(iface)) interfaces.add(candidate);
                        else if (Boolean.FALSE.equals(iface) && superClass == null) superClass = candidate;
                    }
                    if (superClass == null) superClass = "java/lang/Object";
                    out.putNextEntry(new ZipEntry(internal + ".class"));
                    out.write(emptyClassStub(internal, superClass, interfaces));
                    out.closeEntry();
                }
            }
        }
        return new Served(mod, outJar, classes, changed);
    }

    private static java.util.Set<String> clientOnlyHostStubs() {
        java.util.Set<String> names = new java.util.HashSet<>();
        try (InputStream in = FabricLegacyMods.class.getResourceAsStream("/legacyconnector/fabric/client-only-intermediary.txt")) {
            if (in != null) {
                for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        names.add(trimmed.replace('.', '/'));
                    }
                }
            }
        } catch (IOException ignored) {
        }
        try (InputStream in = FabricLegacyMods.class.getResourceAsStream("/legacyconnector/fabric/host-supers.tsv")) {
            if (in != null) {
                for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                    int tab = line.indexOf('\t');
                    String canonical = tab >= 0 ? line.substring(0, tab) : line;
                    if (canonical.startsWith("net/minecraft/client/") || canonical.startsWith("com/mojang/blaze3d/")
                            || canonical.startsWith("com/mojang/realmsclient/")) {
                        names.add(canonical);
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return names;
    }

    /**
     * Minimal class file: public class {@code internal} extends {@code superInternal} implementing
     * {@code interfaces}, with a no-arg constructor.
     */
    private static byte[] emptyClassStub(String internal, String superInternal, List<String> interfaces) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(bytes)) {
            out.writeInt(0xCAFEBABE);
            out.writeShort(0);
            out.writeShort(52);
            out.writeShort(10 + 2 * interfaces.size()); // constant_pool_count = 1 + entries
            // 1: Utf8 internal, 2: Class #1, 3: Utf8 super, 4: Class #3,
            // 5: Utf8 <init>, 6: Utf8 ()V, 7: NameAndType #5 #6, 8: Methodref #4 #7,
            // 9: Utf8 Code, then Utf8/Class pairs for each implemented interface.
            writeUtf8(out, 1, internal);
            out.writeByte(7); out.writeShort(1);
            writeUtf8(out, 3, superInternal);
            out.writeByte(7); out.writeShort(3);
            writeUtf8(out, 5, "<init>");
            writeUtf8(out, 6, "()V");
            out.writeByte(12); out.writeShort(5); out.writeShort(6);
            out.writeByte(10); out.writeShort(4); out.writeShort(7);
            writeUtf8(out, 9, "Code");
            for (int i = 0; i < interfaces.size(); i++) {
                writeUtf8(out, 10 + 2 * i, interfaces.get(i));
                out.writeByte(7); out.writeShort(10 + 2 * i);
            }
            out.writeShort(0x0021); // ACC_PUBLIC | ACC_SUPER
            out.writeShort(2);
            out.writeShort(4);
            out.writeShort(interfaces.size());
            for (int i = 0; i < interfaces.size(); i++) out.writeShort(11 + 2 * i);
            out.writeShort(0); // fields
            out.writeShort(1); // methods
            out.writeShort(0x0001); // public
            out.writeShort(5); // <init>
            out.writeShort(6); // ()V
            out.writeShort(1); // attributes
            out.writeShort(9); // Code
            out.writeInt(17);
            out.writeShort(1); // max_stack
            out.writeShort(1); // max_locals
            out.writeInt(5);
            out.writeByte(0x2a); // aload_0
            out.writeByte(0xb7); out.writeShort(8); // invokespecial #8 (Object.<init>)
            out.writeByte(0xb1); // return
            out.writeShort(0); // exception table
            out.writeShort(0); // code attributes
            out.writeShort(0); // class attributes
        }
        return bytes.toByteArray();
    }

    private static void writeUtf8(java.io.DataOutputStream out, int index, String value) throws IOException {
        out.writeByte(1);
        out.writeUTF(value);
    }

    /** Reads a host class's access flags from the launcher classpath; null when the class is not present. */
    private static Boolean hostIsInterface(String internal) {
        try (InputStream stream = FabricLauncherBase.getLauncher().getTargetClassLoader()
                .getResourceAsStream(internal + ".class")) {
            if (stream == null) return null;
            java.io.DataInputStream in = new java.io.DataInputStream(stream);
            in.readInt(); // magic
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int cpCount = in.readUnsignedShort();
            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> in.skipBytes(in.readUnsignedShort());
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> in.skipBytes(4);
                    case 5, 6 -> { in.skipBytes(8); i++; }
                    case 7, 8, 16, 19, 20 -> in.skipBytes(2);
                    case 15 -> in.skipBytes(3);
                    default -> { return null; }
                }
            }
            return (in.readUnsignedShort() & 0x0200) != 0;
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean isSignatureEntry(String name) {
        String upper = name.toUpperCase(java.util.Locale.ROOT);
        if (!upper.startsWith("META-INF/")) return false;
        String rest = upper.substring("META-INF/".length());
        if (rest.indexOf('/') >= 0) return false; // only top-level META-INF signature files
        return rest.endsWith(".SF") || rest.endsWith(".DSA") || rest.endsWith(".RSA") || rest.endsWith(".EC")
                || rest.startsWith("SIG-");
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
            // A field the host still declares but that legacy code must write through a hook (private final
            // host field, e.g. RangedAttribute.maxValue/minValue): leave the member name unrenamed so the
            // hook pre-pass sees the original Fieldref and routes get/put through the hook/getter tables.
            if (name.startsWith("field_") && members.hook(mod.sourceVersion(), "put", owner, name, desc) != null) return null;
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
            String mapped = members.remapInheritedMember(mod.sourceVersion(), superName, name, desc);
            // A host method declared final (Entity.discard method_31472, getEyeHeight method_5751, ...) cannot
            // be overridden: taking its name throws IncompatibleClassChangeError at class definition, so keep
            // the 1.12.2 override under its legacy declaration name.
            if (members.isFinalHostMethod(mapped)) return null;
            return mapped;
        };
    }

    /**
     * Constructor rewrites: constructors that no longer exist on the Fabric host become static factories.
     * <ul>
     *   <li>1.12.2 {@code new ResourceLocation(...)} — the host constructors are private; routed to
     *       {@code ResourceLocation.fromNamespaceAndPath/parse} (intermediary names stable across 1.21.1
     *       and 1.21.11: {@code method_60655}, {@code method_60654});</li>
     *   <li>1.12.2 {@code new PotionEffect(Potion, ...)} — the host {@code MobEffectInstance} takes
     *       {@code Holder<MobEffect>}; routed to {@code LegacyHooks.newPotionEffect(...)} which wraps the
     *       MobEffect through {@code BuiltInRegistries.MOB_EFFECT.wrapAsHolder}.</li>
     * </ul>
     */
    private static ClassFileRemapper.ConstructorRedirect constructorRedirects(java.util.function.UnaryOperator<String> classMapper) {
        String id = classMapper.apply("net/minecraft/util/ResourceLocation");
        String potionEffect = classMapper.apply("net/minecraft/potion/PotionEffect");
        String potion = classMapper.apply("net/minecraft/potion/Potion");
        boolean relocateOk = potionEffect != null && potionEffect.startsWith("net/minecraft/class_")
                && potion != null && potion.startsWith("net/minecraft/class_");
        return (owner, desc) -> {
            if (owner.equals("net/minecraft/util/ResourceLocation")) {
                if (id == null || !id.startsWith("net/minecraft/class_")) return null;
                String hooks = FabricHostMembers.HOOK_CLASS;
                if (desc.equals("(Ljava/lang/String;Ljava/lang/String;)V")) {
                    return new String[]{"newResourceLocation", "(Ljava/lang/String;Ljava/lang/String;)L" + id + ";", hooks};
                }
                if (desc.equals("(Ljava/lang/String;)V")) {
                    return new String[]{"parseResourceLocation", "(Ljava/lang/String;)L" + id + ";", hooks};
                }
                return null;
            }
            if (owner.equals("net/minecraft/potion/PotionEffect") && relocateOk) {
                String p = "L" + potion + ";";
                String e = "L" + potionEffect + ";";
                String hooks = FabricHostMembers.HOOK_CLASS;
                // The legacy source descriptor names the 1.12.2 canonical Potion; the hook descriptor uses host names.
                String lp = "Lnet/minecraft/potion/Potion;";
                if (desc.equals("(" + lp + "I)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "I)" + e, hooks};
                }
                if (desc.equals("(" + lp + "II)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "II)" + e, hooks};
                }
                if (desc.equals("(" + lp + "IIZ)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "IIZ)" + e, hooks};
                }
                if (desc.equals("(" + lp + "IIZZ)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "IIZZ)" + e, hooks};
                }
            }
            if (owner.equals("net/minecraft/potion/Potion") && desc.equals("(ZI)V")) {
                // 1.12.2 Potion subclasses call super(boolean isBad, int color); point the super call at the
                // superclass shim (the subclass's extends is redirected to the same shim).
                return new String[]{"<init>", "(ZI)V", "org/kylebeep/legacyconnector/fabric/shims/MobEffectLegacyCtorShim"};
            }
            if (owner.equals("net/minecraft/util/SoundEvent") && desc.equals("(Lnet/minecraft/util/ResourceLocation;)V")) {
                String soundEvent = classMapper.apply("net/minecraft/util/SoundEvent");
                String soundId = classMapper.apply("net/minecraft/util/ResourceLocation");
                if (soundEvent != null && soundId != null) {
                    return new String[]{"method_47908", "(L" + soundId + ";)L" + soundEvent + ";", soundEvent};
                }
            }
            if (owner.equals("net/minecraft/block/BlockFire") && desc.equals("()V")) {
                return new String[]{"<init>", "()V", "org/kylebeep/legacyconnector/fabric/shims/FireBlockLegacyCtorShim"};
            }
            if (owner.equals("net/minecraft/item/ItemFishingRod") && desc.equals("()V")) {
                return new String[]{"<init>", "()V", "org/kylebeep/legacyconnector/fabric/shims/FishingRodItemLegacyCtorShim"};
            }
            if (owner.equals("net/minecraft/item/Item") && desc.equals("()V")) {
                // 1.12.2 Item subclasses call the implicit no-arg super constructor; the host Item needs
                // Item.Properties. Point the call at ItemLegacyCtorShim (the subclass extends it too).
                return new String[]{"<init>", "()V", "org/kylebeep/legacyconnector/fabric/shims/ItemLegacyCtorShim"};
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