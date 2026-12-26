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

        if (!failures.isEmpty()) {
            for (String[] failure : failures) {
                System.out.println("FAIL " + failure[0] + " -> " + failure[2] + " (expected " + failure[1] + ")");
            }
            System.exit(1);
        }
        System.out.println("fabric " + FabricHostNames.hostVersion() + " self-check: ok (14 translations + 2 fallbacks + 20 members + "
                + (host1211 ? "2" : "3") + " field getters)");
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