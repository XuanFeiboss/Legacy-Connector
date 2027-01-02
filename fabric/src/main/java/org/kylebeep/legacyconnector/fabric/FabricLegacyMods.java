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
            } else {
                // mcmod.info without mcversion (AttributeFix) or with an unresolved Gradle placeholder
                // ("${mcversion}" in Jump Over Fences): Forge only read mcmod.info up to 1.12.2, so try the
                // jar manifest ("Implementation-Version: 1.12.2-1.0.0") and pack.mcmeta before assuming 1.12.2.
                String guess = guessMcVersion(manifestVersion, packText);
                mcversion = guess != null ? guess : MCMOD_INFO_ERA;
                log("mcmod.info of " + jar.getFileName() + " has mcversion " + (rawMc == null ? "(missing)" : "'" + rawMc + "'")
                        + "; using " + mcversion);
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
        java.util.function.UnaryOperator<String> classMapper = name -> layer.translate(mod.sourceVersion(), name);
        // 1.12.2 Forge classes extend IForgeRegistryEntry.Impl; host Minecraft classes do not, so a mod helper
        // method taking an Impl parameter (e.g. EnchantmentDescriptions' TooltipHandler.getModName) fails
        // verification when a host Enchantment is passed. Descriptor occurrences are erased to Object while
        // raw class references (extends/shim calls) still map to the IForgeRegistryEntry.Impl shim.
        java.util.function.UnaryOperator<String> descriptorMapper = name -> {
            String mapped = classMapper.apply(name);
            return "net/minecraftforge/registries/IForgeRegistryEntry$Impl".equals(mapped) ? "java/lang/Object" : mapped;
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
                    byte[] remapped = ClassFileRemapper.remap(data, classMapper, descriptorMapper, memberMapperFor(mod, members, ownName, data), redirects,
                            fieldGetters, overrideRenamer(mod, members, data), hooks);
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
            return members.remapInheritedMember(mod.sourceVersion(), superName, name, desc);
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
                if (desc.equals("(Ljava/lang/String;Ljava/lang/String;)V")) {
                    return new String[]{"method_60655", "(Ljava/lang/String;Ljava/lang/String;)L" + id + ";"};
                }
                if (desc.equals("(Ljava/lang/String;)V")) {
                    return new String[]{"method_60654", "(Ljava/lang/String;)L" + id + ";"};
                }
                return null;
            }
            if (owner.equals("net/minecraft/potion/PotionEffect") && relocateOk) {
                String p = "L" + potion + ";";
                String e = "L" + potionEffect + ";";
                String hooks = FabricHostMembers.HOOK_CLASS;
                if (desc.equals("(" + p + "I)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "I)" + e, hooks};
                }
                if (desc.equals("(" + p + "II)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "II)" + e, hooks};
                }
                if (desc.equals("(" + p + "IIZ)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "IIZ)" + e, hooks};
                }
                if (desc.equals("(" + p + "IIZZ)V")) {
                    return new String[]{"newPotionEffect", "(" + p + "IIZZ)" + e, hooks};
                }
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