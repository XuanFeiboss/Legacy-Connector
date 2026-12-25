package org.kylebeep.legacyconnector.loader.rule;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-check of the translation layer against the bundled rule tables: prints the size of the single rule
 * and checks one known translation per rule kind (notch name, flat name, legacy forward rename, legacy shim
 * slot, modern rename, modern identity, layer redirect, mod's own class). Exits with status 1 on a mismatch.
 *
 * <p>Run: {@code java -cp <loader classes>:<loader resources> org.kylebeep.legacyconnector.loader.rule.RuleSelfCheck}</p>
 */
public final class RuleSelfCheck {
    private RuleSelfCheck() {}

    public static void main(String[] args) {
        TranslationLayer layer = TranslationLayer.load();
        SingleClassRule rule = layer.rule();
        int modern = 0;
        for (SingleClassRule.Identity identity : rule.identities()) if (identity.modernEra()) modern++;
        System.out.println("single class rule: " + rule.classCount() + " classes (" + modern + " modern era, " + (rule.classCount() - modern)
                + " legacy era), " + rule.aliasCount() + " aliases");

        List<String[]> failures = new ArrayList<>();
        check(layer, failures, "1.7.10", "baj", "legacyconnector/v1_7_10/net/minecraft/client/renderer/ActiveRenderInfo"); // notch name
        check(layer, failures, "1.4.7", "arn", "legacyconnector/v1_7_10/net/minecraft/util/ThreadDownloadResources"); // notch + flat name + canonical fallback
        check(layer, failures, "1.6.4", "net/minecraft/pathfinding/Path", "legacyconnector/v1_7_10/net/minecraft/pathfinding/Path"); // name gap bridged by canonical name
        check(layer, failures, "1.6.4", "net/minecraft/util/Icon", "legacyconnector/v1_7_10/net/minecraft/util/IIcon"); // legacy forward rename
        check(layer, failures, "1.8.9", "net/minecraft/pathfinding/PathEntity", "legacyconnector/v1_12_2/net/minecraft/pathfinding/Path"); // legacy forward rename of another family
        check(layer, failures, "1.12.2", "net/minecraft/block/Block", "legacyconnector/v1_12_2/net/minecraft/block/Block"); // unnamed legacy class: own identity, relocated root
        check(layer, failures, "1.12.2", "com/example/MyMod", "com/example/MyMod"); // mod's own class
        check(layer, failures, "1.15.2", "net/minecraft/client/resources/language/Language", "net/minecraft/client/resources/language/LanguageInfo"); // modern rename
        check(layer, failures, "1.16.5", "net/minecraft/world/level/block/Block", "net/minecraft/world/level/block/Block"); // modern identity
        check(layer, failures, "1.20.1", "com/mojang/blaze3d/vertex/BufferBuilder",
                "org/kylebeep/legacyconnector/v1_20_1/migrate/CompatBufferBuilder"); // redirect to a layer stand-in
        check(layer, failures, "1.14.4", "net/minecraft/world/level/BlockLayer", "org/kylebeep/legacyconnector/v1_14_4/migrate/BlockLayer1144");

        String canonical = layer.canonical("1.6.4", "net/minecraft/util/Icon");
        if (!"net/minecraft/util/IIcon".equals(canonical)) {
            failures.add(new String[] {"canonical(1.6.4, net/minecraft/util/Icon)", "net/minecraft/util/IIcon", canonical});
        }
        if (layer.canonical("1.12.2", "com/example/MyMod") == null) {
            failures.add(new String[] {"canonical(1.12.2, com/example/MyMod)", "com/example/MyMod", "null"});
        }

        if (!failures.isEmpty()) {
            for (String[] failure : failures) {
                System.out.println("FAIL " + failure[0] + " -> " + failure[2] + " (expected " + failure[1] + ")");
            }
            System.exit(1);
        }
        System.out.println("rule self-check: ok (" + 11 + " translations + canonical leg)");
    }

    private static void check(TranslationLayer layer, List<String[]> failures, String version, String name, String expected) {
        String actual = layer.translate(version, name);
        if (!expected.equals(actual)) failures.add(new String[] {version + " " + name, expected, actual});
    }
}