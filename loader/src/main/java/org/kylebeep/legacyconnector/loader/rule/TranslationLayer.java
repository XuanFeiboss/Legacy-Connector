package org.kylebeep.legacyconnector.loader.rule;

import java.util.HashMap;
import java.util.Map;

/**
 * The load-time translation layer: a single class rule built once when the game loads and then only read.
 *
 * <p>Call {@link #load()} once at game load, before mod discovery (the loader's FML locator service is the
 * natural place: it already runs before FML sees a mod). The first call reads the bundled class tables into
 * one {@link SingleClassRule} and picks the host binding; every later translation pass asks the same
 * instance, instead of each pass reading its own per-version table.</p>
 *
 * <p>Translation is two legs of one rule:</p>
 * <pre>
 *   (source version, name)   -- alias row / identity -->   canonical name   -- host binding -->   loader name
 * </pre>
 *
 * <p>Nothing here touches classes of the game or of a mod: the layer only maps internal names (slash form).</p>
 */
public final class TranslationLayer {
    private static volatile TranslationLayer instance;

    private final SingleClassRule rule;
    private final HostBinding host;

    private TranslationLayer(SingleClassRule rule, HostBinding host) {
        this.rule = rule;
        this.host = host;
    }

    /**
     * The layer, loading it on first use. Idempotent and safe to call from several threads: the loader
     * may reach a translation from more than one mod-discovery worker.
     */
    public static TranslationLayer load() {
        TranslationLayer layer = instance;
        if (layer == null) {
            synchronized (TranslationLayer.class) {
                layer = instance;
                if (layer == null) {
                    layer = build(ClassRuleSources.loadAll());
                    instance = layer;
                }
            }
        }
        return layer;
    }

    /** The layer when {@link #load()} already ran, else null. */
    public static TranslationLayer loaded() {
        return instance;
    }

    /** Builds the layer from normalized rule sources (the host binding is the NeoForge 1.21.1 one). */
    public static TranslationLayer build(ClassRuleSources.Sources sources) {
        SingleClassRule rule = rule(sources);

        // Redirect rows are keyed by (version, old name). An old name the rule knows is redirected by its
        // canonical class (so every alias of that class follows); an old name no row mentions is redirected
        // by the exact (version, name) written.
        Map<String, String> byAliasKey = new HashMap<>();
        Map<String, String> byCanonical = new HashMap<>();
        for (Map.Entry<String, String> redirect : sources.redirects().entrySet()) {
            String key = redirect.getKey();
            int tab = key.indexOf('\t');
            String version = key.substring(0, tab), name = key.substring(tab + 1);
            if (rule.knows(version, name)) {
                byCanonical.put(rule.canonicalOf(version, name), redirect.getValue());
            } else {
                byAliasKey.put(key, redirect.getValue());
            }
        }
        return new TranslationLayer(rule, HostBinding.neoForge1211(new HostBinding.Redirects(byAliasKey, byCanonical)));
    }

    /**
     * Builds the layer from normalized rule sources for another host (Fabric 1.21.1, a later host version):
     * the same single rule, the caller's binding as the second leg.
     */
    public static TranslationLayer build(ClassRuleSources.Sources sources, HostBinding host) {
        return new TranslationLayer(rule(sources), host);
    }

    private static SingleClassRule rule(ClassRuleSources.Sources sources) {
        SingleClassRule.Builder builder = SingleClassRule.builder();
        for (ClassRuleSources.Rename rename : sources.renames()) {
            builder.rename(rename.fromVersion(), rename.fromName(), rename.toVersion(), rename.toName());
        }
        return builder.build();
    }

    /** The single class rule this layer resolves against. */
    public SingleClassRule rule() {
        return rule;
    }

    /** The host binding of the running mod loader. */
    public HostBinding host() {
        return host;
    }

    /** First leg alone: a name written in {@code sourceVersion} -> its canonical name (identity for unknown names). */
    public String canonical(String sourceVersion, String internalName) {
        return rule.canonicalOf(sourceVersion, internalName);
    }

    /** Both legs at once: the loader name of a class written as {@code internalName} in {@code sourceVersion}. */
    public String translate(String sourceVersion, String internalName) {
        if (!rule.knows(sourceVersion, internalName)) {
            return host.loaderName(sourceVersion, internalName, internalName, null);
        }
        String canonical = rule.canonicalOf(sourceVersion, internalName);
        return host.loaderName(sourceVersion, internalName, canonical, rule.identityOf(canonical));
    }
}