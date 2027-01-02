package org.kylebeep.legacyconnector.fabric;

import java.util.ArrayList;
import java.util.List;
import org.kylebeep.legacyconnector.loader.rule.TranslationLayer;

/**
 * Headless self-check of the Fabric host mod (one jar per Minecraft host version: 1.21.1, 1.21.11, ...):
 * loads the layer from the classpath exactly as the preLaunch entrypoint does and checks known
 * canonical -> intermediary translations and member translations against the host tables the jar carries.
 *
 * <p>Run from the built jar: {@code java -cp legacyconnector-fabric-<mc>-<ver>.jar
 * org.kylebeep.legacyconnector.fabric.FabricSelfCheck} (exits 1 on mismatch).</p>
 */
public final class FabricSelfCheck {
    private FabricSelfCheck() {}

    public static void main(String[] args) {
        TranslationLayer layer = FabricTranslationLayer.load();
        System.out.println("fabric " + FabricHostNames.hostVersion()
                + " host binding: canonical -> intermediary, loaded via " + FabricHostNames.RESOURCE);

        List<String[]> failures = new ArrayList<>();
        check(layer, failures, "1.21.1", "net/minecraft/world/level/block/Block", "net/minecraft/class_2248"); // 1.21.1 identity -> intermediary
        check(layer, failures, "1.21.1", "net/minecraft/world/item/ItemStack", "net/minecraft/class_1799");
        check(layer, failures, "1.21.1", "net/minecraft/client/resources/language/LanguageInfo", "net/minecraft/class_1077");
        check(layer, failures, "1.21.1", "net/minecraft/server/MinecraftServer", "net/minecraft/server/MinecraftServer"); // unobfuscated in 1.21.1
        check(layer, failures, "1.20.1", "net/minecraft/world/level/block/Block", "net/minecraft/class_2248"); // modern identity
        check(layer, failures, "1.19.2", "net/minecraft/world/item/ItemStack", "net/minecraft/class_1799");
        check(layer, failures, "1.16.5", "net/minecraft/world/level/block/Block", "net/minecraft/class_2248");
        check(layer, failures, "1.15.2", "net/minecraft/client/resources/language/Language", "net/minecraft/class_1077"); // modern rename -> intermediary
        check(layer, failures, "1.13.2", "net/minecraft/world/level/block/Block", "net/minecraft/class_2248");
        check(layer, failures, "1.20.1", "com/mojang/blaze3d/vertex/BufferBuilder", "net/minecraft/class_287"); // unnamed class, still a 1.21.1 class
        check(layer, failures, "1.12.2", "com/example/MyMod", "com/example/MyMod"); // mod's own class untouched
        check(layer, failures, "1.12.2", "net/minecraft/block/Block", "net/minecraft/class_2248"); // 1.12.2 flattening -> Mojang -> intermediary
        check(layer, failures, "1.12.2", "net/minecraft/item/ItemStack", "net/minecraft/class_1799"); // the Flattening's package move + ItemStack stable
        check(layer, failures, "1.12.2", "net/minecraft/entity/player/EntityPlayer", "net/minecraft/class_1657"); // EntityPlayer -> Player

        // legacy-only class: Fabric has no shim slot in this slice, so it stays at its canonical name
        String icon = layer.translate("1.6.4", "net/minecraft/util/Icon");
        if (!"net/minecraft/util/IIcon".equals(icon)) {
            failures.add(new String[] {"1.6.4 net/minecraft/util/Icon", "net/minecraft/util/IIcon", icon});
        }
        String baj = layer.translate("1.7.10", "baj");
        if (!"net/minecraft/client/renderer/ActiveRenderInfo".equals(baj)) {
            failures.add(new String[] {"1.7.10 baj", "net/minecraft/client/renderer/ActiveRenderInfo", baj});
        }

        // member-name leg: SRG id -> canonical 1.21.1 name -> intermediary name
        FabricHostMembers members = FabricHostMembers.load(layer);
        System.out.println("member tables: " + members.srgRows() + " SRG -> canonical, " + members.intermediaryRows() + " canonical -> intermediary");
        checkMember(members, failures, "1.12.2", "net/minecraft/item/ItemStack", "func_77973_b",
                "()Lnet/minecraft/item/Item;", "method_7909"); // getItem()LItem;
        checkMember(members, failures, "1.12.2", "net/minecraft/util/math/MathHelper", "func_76128_c", "(D)I", "method_15357"); // floor
        checkMember(members, failures, "1.12.2", "net/minecraft/item/ItemStack", "field_77994_a", "I", "field_8031"); // count
        // members Mojang renamed after 1.14.4: the old srg-mojang table gave the 1.14.4 name and the host lookup missed
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/Entity", "func_70093_af", "()Z", "method_5715"); // isSneaking -> isShiftKeyDown
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/EntityLivingBase", "func_70685_l",
                "(Lnet/minecraft/entity/Entity;)Z", "method_6057"); // canSee -> hasLineOfSight
        checkMember(members, failures, "1.12.2", "net/minecraft/item/Item", "func_77639_j", "()I", "method_7882"); // getMaxStackSize -> getDefaultMaxStackSize
        checkMember(members, failures, "1.12.2", "net/minecraft/init/Blocks", "field_150349_c",
                "Lnet/minecraft/block/Block;", "field_10479"); // GRASS -> SHORT_GRASS
        checkMember(members, failures, "1.12.2", "net/minecraft/world/chunk/Chunk", "func_150813_a",
                "(Lnet/minecraft/tileentity/TileEntity;)V", "method_12216"); // addBlockEntity -> addAndRegisterBlockEntity
        checkMember(members, failures, "1.12.2", "net/minecraft/stats/StatList", "field_188097_g",
                "Lnet/minecraft/util/ResourceLocation;", "field_15417"); // PLAY_ONE_MINUTE -> PLAY_TIME
        // inherited members: 1.12.2 bytecode names them through the subclass it knows, the host table keys
        // them on the declaring owner, so the canonical superclass / interface chain is searched
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/EntityLiving", "func_70047_e",
                "()F", "method_5751"); // Mob.getEyeHeight -> declared on Entity
        checkMember(members, failures, "1.12.2", "net/minecraft/world/World", "func_175625_s",
                "(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/tileentity/TileEntity;", "method_8321"); // World.getTileEntity -> BlockGetter.getBlockEntity
        checkMember(members, failures, "1.12.2", "net/minecraft/world/World", "func_180495_p",
                "(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/state/IBlockState;", "method_8320"); // World.getBlockState -> BlockGetter.getBlockState
        checkMember(members, failures, "1.12.2", "net/minecraft/block/state/IBlockState", "func_177230_c",
                "()Lnet/minecraft/block/Block;", "method_26204"); // IBlockState.getBlock -> BlockBehaviour$BlockStateBase.getBlock
        // real-mod rows: srg-canonical-extra.tsv (Mob AI getters, GoalSelector/WrappedGoal fields, ItemStack damage)
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/EntityLiving", "func_70671_ap",
                "()Lnet/minecraft/entity/ai/EntityLookHelper;", "method_5988"); // getLookControl
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/EntityLiving", "func_70661_as",
                "()Lnet/minecraft/pathfinding/PathNavigate;", "method_5942"); // getNavigation
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/ai/EntityAITasks", "field_75782_a",
                "Ljava/util/Set;", "field_6461"); // availableGoals
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/ai/EntityAITasks$EntityAITaskEntry", "field_75733_a",
                "Lnet/minecraft/entity/ai/EntityAIBase;", "field_18416"); // WrappedGoal.goal
        checkMember(members, failures, "1.12.2", "net/minecraft/item/ItemStack", "func_77964_b", "(I)V", "method_7974"); // setDamageValue
        // members a mod class inherits from its Minecraft superclass but references through its own name
        String inherited = members.remapInheritedMember("1.12.2", "net/minecraft/entity/ai/EntityLookHelper",
                "field_75659_a", "Lnet/minecraft/entity/EntityLiving;");
        if (!"field_6361".equals(inherited)) {
            failures.add(new String[] {"inherited EntityLookHelper#field_75659_a", "field_6361", String.valueOf(inherited)});
        }
        // a superclass method an override candidate would answer to (tick), and a non-Minecraft superclass (null)
        String superMethod = members.remapInheritedMember("1.12.2", "net/minecraft/entity/ai/EntityLookHelper",
                "func_75649_a", "()V");
        if (!"method_6231".equals(superMethod)) {
            failures.add(new String[] {"inherited EntityLookHelper#func_75649_a", "method_6231", String.valueOf(superMethod)});
        }
        String nonMinecraft = members.remapInheritedMember("1.12.2", "java/lang/Object", "func_75649_a", "()V");
        if (nonMinecraft != null) {
            failures.add(new String[] {"non-Minecraft superclass", "null", nonMinecraft});
        }
        // client-only classes: the hierarchy table covers the client jar too (LocalPlayer -> ... -> Player),
        // so a client handler naming ClientPlayerEntity fields / methods resolves through the chain
        checkMember(members, failures, "1.12.2", "net/minecraft/client/entity/EntityPlayerSP", "field_71068_ca",
                "I", "field_7520"); // experienceLevel declared on Player
        checkMember(members, failures, "1.12.2", "net/minecraft/client/entity/EntityPlayerSP", "func_184614_ca",
                "()Lnet/minecraft/item/ItemStack;", "method_6047"); // getHeldItem -> LivingEntity.getMainHandItem
        // extra rows found by real mods: Entity.getPosition -> Entity.blockPosition() (EntityAccess method),
        // EntityLookHelper.updateRotation -> LookControl.rotateTowards
        checkMember(members, failures, "1.12.2", "net/minecraft/entity/Entity", "func_180425_c",
                "()Lnet/minecraft/util/math/BlockPos;", "method_24515");
        boolean host1211 = !"1.21.1".equals(FabricHostNames.hostVersion());
        if (!host1211) { // LookControl.rotateTowards is gone in 1.21.11 (the host table filters the row out)
            checkMember(members, failures, "1.12.2", "net/minecraft/entity/ai/EntityLookHelper", "func_75652_a",
                    "(FFF)F", "method_6229");
        }
        // field-read -> getter redirects: Entity.posX -> getX()D, Entity.dead -> isRemoved()Z
        checkGetter(members, failures, "net/minecraft/entity/Entity", "field_70165_t", "D", "method_23317", "()D");
        checkGetter(members, failures, "net/minecraft/entity/Entity", "field_70161_v", "D", "method_23321", "()D");
        if (!host1211) { // Entity.isRemoved is gone in 1.21.11
            checkGetter(members, failures, "net/minecraft/entity/Entity", "field_70128_L", "Z", "method_31481", "()Z");
        }
        String[] noGetter = members.remapFieldGetter("1.12.2", "net/minecraft/entity/Entity", "field_70181_x", "D");
        if (noGetter != null) failures.add(new String[] {"no getter for Entity.motionY", "null", noGetter[0] + noGetter[1]});

        // shape-change hooks: members whose host counterpart exists under another shape route through LegacyHooks
        checkHook(members, failures, "method", "net/minecraft/util/math/MathHelper", "func_76133_a", "(D)F",
                "sqrtD", "(D)F"); // Mth.sqrt(double) -> float Mth.sqrt(float)
        checkHook(members, failures, "method", "net/minecraft/item/ItemStack", "func_82833_r", "()Ljava/lang/String;",
                "itemDisplayName", "(Lnet/minecraft/class_1799;)Ljava/lang/String;"); // getDisplayName()String -> Component
        checkHook(members, failures, "method", "net/minecraft/world/World", "func_72900_e",
                "(Lnet/minecraft/entity/Entity;)V", "discard", "(Lnet/minecraft/class_1937;Lnet/minecraft/class_1297;)V");
        checkHook(members, failures, "method", "net/minecraft/world/World", "func_175678_i",
                "(Lnet/minecraft/util/math/BlockPos;)Z", "isBlockFullCube", "(Lnet/minecraft/class_1937;Lnet/minecraft/class_2338;)Z");
        checkHook(members, failures, "method", "net/minecraft/entity/EntityLiving", "func_70681_au", "()Ljava/util/Random;",
                "entityRandom", "(Lnet/minecraft/class_1297;)Ljava/util/Random;"); // declared on Entity, named via Mob
        checkHook(members, failures, "method", "net/minecraft/entity/Entity", "func_70015_d", "(I)V",
                "setSecondsOnFire", "(Lnet/minecraft/class_1297;I)V");
        checkHook(members, failures, "get", "net/minecraft/entity/Entity", "field_70159_w", "D",
                "motionX", "(Lnet/minecraft/class_1297;)D");
        checkHook(members, failures, "put", "net/minecraft/entity/Entity", "field_70181_x", "D",
                "setMotionY", "(Lnet/minecraft/class_1297;D)V");
        checkHook(members, failures, "put", "net/minecraft/entity/EntityLiving", "field_70165_t", "D",
                "setX", "(Lnet/minecraft/class_1297;D)V"); // Entity.x write -> setPos (read stays a getter redirect)
        checkHook(members, failures, "get", "net/minecraft/entity/Entity", "field_70146_Z", "Ljava/util/Random;",
                "entityRandom", "(Lnet/minecraft/class_1297;)Ljava/util/Random;");
        checkHook(members, failures, "method", "net/minecraft/util/IThreadListener", "func_152344_a",
                "(Ljava/lang/Runnable;)Lcom/google/common/util/concurrent/ListenableFuture;",
                "addScheduledTask", "(Ljava/lang/Object;Ljava/lang/Runnable;)Ljava/lang/Object;");
        checkHook(members, failures, "get", "net/minecraft/entity/SharedMonsterAttributes", "field_111267_a",
                "Lnet/minecraft/entity/ai/attributes/IAttribute;", "attributeMaxHealth", "()Lnet/minecraft/class_1320;");
        checkHook(members, failures, "method", "net/minecraft/entity/ai/attributes/RangedAttribute", "func_111108_a",
                "()Ljava/lang/String;", "attributeName", "(Lnet/minecraft/class_1320;)Ljava/lang/String;");
        checkHook(members, failures, "put", "net/minecraft/entity/ai/attributes/RangedAttribute", "field_111118_b", "D",
                "setRangedAttributeMax", "(Lnet/minecraft/class_1320;D)V");
        checkHook(members, failures, "method", "net/minecraftforge/registries/IForgeRegistryEntry$Impl", "getRegistryName",
                "()Lnet/minecraft/util/ResourceLocation;", "registryNameOf", "(Ljava/lang/Object;)Lnet/minecraft/class_2960;");
        // eighth round: potion Holder conversions, data-driven enchantment lookup/level, XP orb value,
        // LookControl.hasWanted, Material shim / getMaterial, Biome.getMobs
        checkHook(members, failures, "method", "net/minecraft/potion/PotionEffect", "func_188419_a",
                "()Lnet/minecraft/potion/Potion;", "potionEffectType",
                "(Lnet/minecraft/class_1293;)Lnet/minecraft/class_1291;");
        checkHook(members, failures, "method", "net/minecraft/entity/EntityLivingBase", "func_70660_b",
                "(Lnet/minecraft/potion/Potion;)Lnet/minecraft/potion/PotionEffect;", "livingGetPotionEffect",
                "(Lnet/minecraft/class_1309;Lnet/minecraft/class_1291;)Lnet/minecraft/class_1293;");
        checkHook(members, failures, "method", "net/minecraft/entity/EntityLivingBase", "func_184589_d",
                "(Lnet/minecraft/potion/Potion;)V", "livingRemovePotionEffect",
                "(Lnet/minecraft/class_1309;Lnet/minecraft/class_1291;)V");
        checkHook(members, failures, "method", "net/minecraft/entity/EntityLivingBase", "func_70690_d",
                "(Lnet/minecraft/potion/PotionEffect;)V", "livingAddPotionEffect",
                "(Lnet/minecraft/class_1309;Lnet/minecraft/class_1293;)V");
        checkHook(members, failures, "method", "net/minecraft/enchantment/Enchantment", "func_180305_b",
                "(Ljava/lang/String;)Lnet/minecraft/enchantment/Enchantment;", "enchantmentByLocation",
                "(Ljava/lang/String;)Lnet/minecraft/class_1887;");
        checkHook(members, failures, "method", "net/minecraft/enchantment/EnchantmentHelper", "func_77506_a",
                "(Lnet/minecraft/enchantment/Enchantment;Lnet/minecraft/item/ItemStack;)I", "itemEnchantmentLevel",
                "(Lnet/minecraft/class_1887;Lnet/minecraft/class_1799;)I");
        checkHook(members, failures, "get", "net/minecraft/entity/item/EntityXPOrb", "field_70530_e", "I",
                "experienceOrbValue", "(Lnet/minecraft/class_1303;)I");
        checkHook(members, failures, "put", "net/minecraft/entity/item/EntityXPOrb", "field_70530_e", "I",
                "setExperienceOrbValue", "(Lnet/minecraft/class_1303;I)V");
        checkHook(members, failures, "get", "net/minecraft/entity/ai/EntityLookHelper", "field_75655_d", "Z",
                "lookControlHasWanted", "(Lnet/minecraft/class_1333;)Z");
        checkHook(members, failures, "put", "net/minecraft/entity/ai/EntityLookHelper", "field_75655_d", "Z",
                "setLookControlHasWanted", "(Lnet/minecraft/class_1333;Z)V");
        checkHook(members, failures, "method", "net/minecraft/block/state/IBlockState", "func_185904_a",
                "()Lnet/minecraft/block/material/Material;", "blockStateMaterial",
                "(Lnet/minecraft/class_2680;)Lnet/minecraft/world/level/material/Material;");
        checkHook(members, failures, "method", "net/minecraft/world/biome/Biome", "func_76747_a",
                "(Lnet/minecraft/entity/EnumCreatureType;)Ljava/util/List;", "biomeGetMobs",
                "(Lnet/minecraft/class_1959;Lnet/minecraft/class_1311;)Ljava/util/List;");

        if (!failures.isEmpty()) {
            for (String[] failure : failures) {
                System.out.println("FAIL " + failure[0] + " -> " + failure[2] + " (expected " + failure[1] + ")");
            }
            System.exit(1);
        }
        System.out.println("fabric " + FabricHostNames.hostVersion() + " self-check: ok (14 translations + 2 fallbacks + 20 members + "
                + (host1211 ? "2" : "3") + " field getters + 27 hook assertions, " + members.hookRows() + " hook rules)");
    }

    private static void checkHook(FabricHostMembers members, List<String[]> failures, String kind, String owner,
            String name, String desc, String expectedName, String expectedDesc) {
        String[] actual = members.hook("1.12.2", kind, owner, name, desc);
        if (actual == null || !FabricHostMembers.HOOK_CLASS.equals(actual[0]) || !expectedName.equals(actual[1])
                || !expectedDesc.equals(actual[2])) {
            failures.add(new String[] {kind + " hook " + owner + "#" + name + desc, expectedName + expectedDesc,
                    actual == null ? "null" : actual[0] + "." + actual[1] + actual[2]});
        }
    }

    private static void check(TranslationLayer layer, List<String[]> failures, String version, String name, String expected) {
        String actual = layer.translate(version, name);
        if (!expected.equals(actual)) failures.add(new String[] {version + " " + name, expected, actual});
    }

    private static void checkMember(FabricHostMembers members, List<String[]> failures, String version,
            String owner, String name, String desc, String expected) {
        String actual = members.remapMember(version, owner, name, desc);
        if (!expected.equals(actual)) {
            failures.add(new String[] {"member " + owner + "#" + name + desc, expected, String.valueOf(actual)});
        }
    }

    private static void checkGetter(FabricHostMembers members, List<String[]> failures, String owner,
            String name, String desc, String expectedName, String expectedDesc) {
        String[] actual = members.remapFieldGetter("1.12.2", owner, name, desc);
        if (actual == null || !expectedName.equals(actual[0]) || !expectedDesc.equals(actual[1])) {
            failures.add(new String[] {"field getter " + owner + "#" + name + ":" + desc, expectedName + expectedDesc,
                    actual == null ? "null" : actual[0] + actual[1]});
        }
    }
}