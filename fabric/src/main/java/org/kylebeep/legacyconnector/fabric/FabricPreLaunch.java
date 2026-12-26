package org.kylebeep.legacyconnector.fabric;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.kylebeep.legacyconnector.loader.rule.SingleClassRule;
import org.kylebeep.legacyconnector.loader.rule.TranslationLayer;

/**
 * Fabric {@code preLaunch} entrypoint: runs when the game loads, before Minecraft's classes are read.
 * It builds the single-rule translation layer with the Fabric 1.21.1 host binding (canonical 1.21.1
 * Mojang name -> intermediary name), then runs the translation pipeline: legacy Forge mod jars in
 * {@code mods/} are remapped through the layer and put on the game classpath.
 */
public final class FabricPreLaunch implements PreLaunchEntrypoint {
    /** Log line prefix. */
    public static final String PREFIX = "[legacyconnector-fabric]";

    @Override
    public void onPreLaunch() {
        TranslationLayer layer = FabricTranslationLayer.load();
        SingleClassRule rule = layer.rule();
        int modern = 0;
        for (SingleClassRule.Identity identity : rule.identities()) {
            if (identity.modernEra()) modern++;
        }
        System.out.println(PREFIX + " translation layer loaded at preLaunch: single class rule " + rule.classCount()
                + " classes (" + modern + " modern era, " + (rule.classCount() - modern) + " legacy era), "
                + rule.aliasCount() + " aliases; host Fabric " + FabricHostNames.hostVersion() + " (intermediary)");
        System.out.println(PREFIX + " check: 1.21.1 net/minecraft/world/level/block/Block -> "
                + layer.translate("1.21.1", "net/minecraft/world/level/block/Block"));
        try {
            FabricLegacyMods.serveAll(FabricLoader.getInstance().getGameDir(), layer);
        } catch (Throwable t) {
            System.out.println(PREFIX + " legacy mod pipeline failed: " + t);
            t.printStackTrace(System.out);
        }
    }
}