package org.kylebeep.legacyconnector.fabric;

import java.util.Map;
import org.kylebeep.legacyconnector.loader.rule.ClassRuleSources;
import org.kylebeep.legacyconnector.loader.rule.HostBinding;
import org.kylebeep.legacyconnector.loader.rule.TranslationLayer;

/**
 * The translation layer as a Fabric host loads it: the same single class rule (built from the bundled
 * class tables) and the Fabric host binding (canonical 1.21.1 Mojang name -> the intermediary name of the
 * Minecraft version this jar was built for, see {@link FabricHostNames#hostVersion()}).
 *
 * <p>One source serves every Fabric host version: the jar carries the host tables generated at build
 * time for its Minecraft version (1.21.1, 1.21.11, ...), and this class only picks them up.</p>
 *
 * <p>Held in one static instance: the layer is built once, on the first call, and only read afterwards.</p>
 */
public final class FabricTranslationLayer {
    private static volatile TranslationLayer instance;

    private FabricTranslationLayer() {}

    /** The layer, building it on first use. Idempotent and thread-safe. */
    public static TranslationLayer load() {
        TranslationLayer layer = instance;
        if (layer == null) {
            synchronized (FabricTranslationLayer.class) {
                layer = instance;
                if (layer == null) {
                    Map<String, String> names = FabricHostNames.load();
                    layer = TranslationLayer.build(ClassRuleSources.loadAll(), HostBinding.fabric(names));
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
}