package org.kylebeep.legacyconnector.fabric;

import java.util.Map;
import org.kylebeep.legacyconnector.loader.rule.ClassRuleSources;
import org.kylebeep.legacyconnector.loader.rule.HostBinding;
import org.kylebeep.legacyconnector.loader.rule.TranslationLayer;

/**
 * The translation layer as the Fabric 1.21.1 host loads it: the same single class rule (built from the
 * bundled class tables) and the Fabric 1.21.1 host binding (canonical 1.21.1 name -> intermediary name).
 *
 * <p>Held in one static instance: the layer is built once, on the first call, and only read afterwards.</p>
 */
public final class Fabric1211TranslationLayer {
    private static volatile TranslationLayer instance;

    private Fabric1211TranslationLayer() {}

    /** The layer, building it on first use. Idempotent and thread-safe. */
    public static TranslationLayer load() {
        TranslationLayer layer = instance;
        if (layer == null) {
            synchronized (Fabric1211TranslationLayer.class) {
                layer = instance;
                if (layer == null) {
                    Map<String, String> names = Fabric1211Names.load();
                    layer = TranslationLayer.build(ClassRuleSources.loadAll(), HostBinding.fabric1211(names));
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