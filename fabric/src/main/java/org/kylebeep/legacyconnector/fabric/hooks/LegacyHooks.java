package org.kylebeep.legacyconnector.fabric.hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.WeakHashMap;
import net.minecraft.class_1291;
import net.minecraft.class_1293;
import net.minecraft.class_1297;
import net.minecraft.class_1303;
import net.minecraft.class_1309;
import net.minecraft.class_1311;
import net.minecraft.class_1320;
import net.minecraft.class_1333;
import net.minecraft.class_1799;
import net.minecraft.class_1887;
import net.minecraft.class_1937;
import net.minecraft.class_1959;
import net.minecraft.class_2338;
import net.minecraft.class_243;
import net.minecraft.class_2561;
import net.minecraft.class_2680;
import net.minecraft.class_2960;
import net.minecraft.class_3486;
import net.minecraft.class_3610;
import net.minecraft.class_5134;
import net.minecraft.class_5321;
import net.minecraft.class_5819;
import net.minecraft.class_6880;
import net.minecraft.class_7923;
import net.minecraft.class_9304;
import net.minecraft.world.level.material.Material;

/**
 * Runtime end of {@link org.kylebeep.legacyconnector.fabric.ClassFileRemapper.HookRedirect}: static methods a
 * 1.12.2 mod's member access is rewritten to call when the host keeps the same capability under another shape
 * (changed descriptor, renamed API, field folded into getter/setter logic).
 *
 * <p>Written in Fabric intermediary names ({@code class_*} / {@code method_*} / {@code field_*} ids that are
 * identical on 1.21.1 and 1.21.11), so this class is never run through the translation layer. The hook tables
 * that pick these methods live in {@code FabricHostMembers} (METHOD_HOOKS / FIELD_GET_HOOKS /
 * FIELD_PUT_HOOKS); each instance-member hook takes the receiver as its first parameter, mirroring the stack
 * the original {@code invokevirtual} / {@code getfield} / {@code putfield} instruction popped.</p>
 */
public final class LegacyHooks {
    private LegacyHooks() {}

    // ---- net/minecraft/util/Mth|sqrt|(D)F -> float Mth.sqrt(double) ----

    public static float sqrtD(double value) {
        return (float) Math.sqrt(value);
    }

    // ---- net/minecraft/world/item/ItemStack|getDisplayName|()Ljava/lang/String; ----

    /** 1.12.2 {@code ItemStack.getDisplayName()} returned a plain String; the host method returns a Component. */
    public static String itemDisplayName(class_1799 stack) {
        if (stack == null) return "";
        class_2561 name = stack.method_7964(); // getHoverName()
        return name == null ? "" : name.getString();
    }

    // ---- net/minecraft/world/level/Level|removeEntity|(Entity)V ----

    public static void discard(class_1937 level, class_1297 entity) {
        if (entity != null) entity.method_31472(); // discard()
    }

    // ---- net/minecraft/world/level/Level|isBlockFullCube|(BlockPos)Z ----

    public static boolean isBlockFullCube(class_1937 level, class_2338 pos) {
        class_2680 state = level.method_8320(pos); // getBlockState(pos)
        return state != null && state.method_26234(level, pos); // isCollisionShapeFullBlock(level, pos)
    }

    // ---- net/minecraft/world/entity/Entity|setSecondsOnFire|(I)V ----

    /** 1.12.2 {@code setFire(int seconds)} -> host {@code igniteForSeconds(float seconds)}. */
    public static void setSecondsOnFire(class_1297 entity, int seconds) {
        if (entity != null) entity.method_5639((float) seconds);
    }

    // ---- Entity.motionX/Y/Z (D) <-> getDeltaMovement() / setDeltaMovement(x, y, z) ----

    public static double motionX(class_1297 entity) {
        return entity.method_18798().field_1352;
    }

    public static double motionY(class_1297 entity) {
        return entity.method_18798().field_1351;
    }

    public static double motionZ(class_1297 entity) {
        return entity.method_18798().field_1350;
    }

    public static void setMotionX(class_1297 entity, double value) {
        class_243 motion = entity.method_18798();
        entity.method_18800(value, motion.field_1351, motion.field_1350);
    }

    public static void setMotionY(class_1297 entity, double value) {
        class_243 motion = entity.method_18798();
        entity.method_18800(motion.field_1352, value, motion.field_1350);
    }

    public static void setMotionZ(class_1297 entity, double value) {
        class_243 motion = entity.method_18798();
        entity.method_18800(motion.field_1352, motion.field_1351, value);
    }

    // ---- Entity.x/y/z (D) writes -> setPos(x, y, z) (reads already go through the field->getter redirect) ----

    public static void setX(class_1297 entity, double value) {
        entity.method_5814(value, entity.method_23318(), entity.method_23321());
    }

    public static void setY(class_1297 entity, double value) {
        entity.method_5814(entity.method_23317(), value, entity.method_23321());
    }

    public static void setZ(class_1297 entity, double value) {
        entity.method_5814(entity.method_23317(), entity.method_23318(), value);
    }

    // ---- 1.12.2 Forge IThreadListener.addScheduledTask(Runnable)ListenableFuture ----

    /**
     * 1.12.2 {@code WorldServer implements IThreadListener}; in the host {@code ServerLevel} no longer implements
     * {@code BlockableEventLoop}, so the interface call is rewritten here. Legacy mods only use it to hop back
     * to the server thread (e.g. from a network/event callback); we already run on the calling thread, so
     * executing the task inline is the same semantics the original sync task queue had.
     */
    public static Object addScheduledTask(Object owner, Runnable task) {
        if (task != null) task.run();
        return null;
    }

    // ---- IForgeRegistryEntry.Impl.getRegistryName() on an Object-erased parameter ----

    /** Reads the registry name through the shim interface; host classes are not registry entries, so null. */
    public static class_2960 registryNameOf(Object entry) {
        if (entry instanceof net.minecraftforge.registries.IForgeRegistryEntry<?> registryEntry) {
            return registryEntry.getRegistryName();
        }
        return null;
    }

    // ---- SharedMonsterAttributes constants (1.12.2: IAttribute, host: Holder<Attribute>) ----

    public static class_1320 attributeMaxHealth() {
        return attribute(class_5134.field_23716); // MAX_HEALTH
    }

    public static class_1320 attributeFollowRange() {
        return attribute(class_5134.field_23717); // FOLLOW_RANGE
    }

    public static class_1320 attributeKnockbackResistance() {
        return attribute(class_5134.field_23718); // KNOCKBACK_RESISTANCE
    }

    public static class_1320 attributeMovementSpeed() {
        return attribute(class_5134.field_23719); // MOVEMENT_SPEED
    }

    public static class_1320 attributeFlyingSpeed() {
        return attribute(class_5134.field_23720); // FLYING_SPEED
    }

    public static class_1320 attributeAttackDamage() {
        return attribute(class_5134.field_23721); // ATTACK_DAMAGE
    }

    public static class_1320 attributeAttackKnockback() {
        return attribute(class_5134.field_23722); // ATTACK_KNOCKBACK
    }

    public static class_1320 attributeAttackSpeed() {
        return attribute(class_5134.field_23723); // ATTACK_SPEED
    }

    public static class_1320 attributeArmor() {
        return attribute(class_5134.field_23724); // ARMOR
    }

    public static class_1320 attributeArmorToughness() {
        return attribute(class_5134.field_23725); // ARMOR_TOUGHNESS
    }

    public static class_1320 attributeLuck() {
        return attribute(class_5134.field_23726); // LUCK
    }

    private static class_1320 attribute(class_6880 holder) {
        if (holder == null) return null;
        Object value = holder.comp_349(); // Holder.value()
        return value instanceof class_1320 attribute ? attribute : null;
    }

    // ---- Attribute.getName() -> host getDescriptionId() ----

    public static String attributeName(class_1320 attribute) {
        return attribute == null ? "" : attribute.method_26830(); // getDescriptionId()
    }

    // ---- RangedAttribute maxValue/minValue writes (1.12.2 mutable fields; host fields are private final) ----

    public static void setRangedAttributeMax(class_1320 attribute, double value) {
        setAttributeBound(attribute, "field_6351", "maxValue", value);
    }

    public static void setRangedAttributeMin(class_1320 attribute, double value) {
        setAttributeBound(attribute, "field_6353", "minValue", value);
    }

    /**
     * The host keeps {@code RangedAttribute.maxValue/minValue} as private final doubles; legacy mods (e.g.
     * AttributeFix) raise the cap by writing the field. Reflective Field.setDouble with setAccessible succeeds
     * on non-static final fields, which preserves that behaviour without touching the field layout.
     */
    private static void setAttributeBound(Object attribute, String intermediaryName, String mojangName, double value) {
        if (attribute == null) return;
        for (Class<?> type = attribute.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (String name : new String[]{intermediaryName, mojangName}) {
                try {
                    Field field = type.getDeclaredField(name);
                    if (field.getType() != double.class) continue;
                    field.setAccessible(true);
                    field.setDouble(attribute, value);
                    return;
                } catch (NoSuchFieldException ignored) {
                    // try the next candidate name / declaring class
                } catch (Throwable ignored) {
                    return;
                }
            }
        }
    }

    // ---- Entity.random / World.random: 1.12.2 java.util.Random -> host RandomSource ----

    public static Random entityRandom(class_1297 entity) {
        return randomFor(entity, entity.method_59922()); // getRandom()
    }

    public static Random levelRandom(class_1937 level) {
        return randomFor(level, level.method_8409()); // LevelAccessor.getRandom()
    }

    private static final Map<Object, Random> RANDOMS = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * One java.util.Random view per owner object, created lazily and cached weakly so repeated legacy reads
     * share the adapter (and its nextGaussian state). The adapter draws from the owner's RandomSource, so
     * legacy code and the host consume the same sequence.
     */
    private static Random randomFor(Object owner, class_5819 source) {
        Random existing = RANDOMS.get(owner);
        if (existing == null) {
            existing = new RandomSourceAdapter(source);
            RANDOMS.put(owner, existing);
        }
        return existing;
    }

    /** java.util.Random backed by a host RandomSource (all draws forwarded, no separate seed state). */
    private static final class RandomSourceAdapter extends Random {
        private final class_5819 source;

        RandomSourceAdapter(class_5819 source) {
            super(0L);
            this.source = source;
        }

        @Override
        protected int next(int bits) {
            long next = ((long) source.method_43054() << 32) ^ (source.method_43054() & 0xFFFFFFFFL);
            return (int) (next >>> (64 - bits));
        }

        @Override
        public int nextInt(int bound) {
            return source.method_43048(bound);
        }

        @Override
        public int nextInt() {
            return source.method_43054();
        }

        @Override
        public long nextLong() {
            return source.method_43055();
        }

        @Override
        public boolean nextBoolean() {
            return source.method_43056();
        }

        @Override
        public float nextFloat() {
            return source.method_43057();
        }

        @Override
        public double nextDouble() {
            return source.method_43058();
        }

        @Override
        public synchronized double nextGaussian() {
            return source.method_43059();
        }

        @Override
        public void nextBytes(byte[] bytes) {
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = (byte) source.method_43054();
            }
        }

        @Override
        public void setSeed(long seed) {
            // java.util.Random's own constructor calls setSeed before our field is assigned.
            if (source != null) source.method_43052(seed);
        }
    }

    // ---- ExperienceOrb.value (1.12.2 field_70530_e): 1.21.11 folded it into Entity data (setValue/getValue) ----

    public static int experienceOrbValue(class_1303 orb) {
        return orb == null ? 0 : orb.method_5919(); // getValue()
    }

    public static void setExperienceOrbValue(class_1303 orb, int value) {
        if (orb == null) return;
        // 1.21.11: public setValue(int) = method_66666.
        for (Class<?> type = orb.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Method setter = type.getDeclaredMethod("method_66666", int.class);
                setter.setAccessible(true);
                setter.invoke(orb, value);
                return;
            } catch (NoSuchMethodException ignored) {
                // look in the superclass, then fall back to the 1.21.1 field
            } catch (Throwable ignored) {
                return;
            }
        }
        // 1.21.1: private int field_6159 (value).
        for (Class<?> type = orb.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (String name : new String[]{"field_6159", "value"}) {
                try {
                    Field field = type.getDeclaredField(name);
                    if (field.getType() != int.class) continue;
                    field.setAccessible(true);
                    field.setInt(orb, value);
                    return;
                } catch (NoSuchFieldException ignored) {
                    // next candidate
                } catch (Throwable ignored) {
                    return;
                }
            }
        }
    }

    // ---- LookControl.hasWanted (1.12.2 EntityLookHelper.field_75655_d) ----

    /**
     * 1.12.2 EntityLookHelper kept a mutable hasWanted flag; the host LookControl no longer stores it.
     * Mods that subclass EntityLookHelper (AI Improvements' FixedEntityLookHelper) still read/write the field
     * through their own class, so the state is kept per control instance here.
     */
    private static final Map<Object, Boolean> LOOK_WANTED = Collections.synchronizedMap(new WeakHashMap<>());

    public static boolean lookControlHasWanted(class_1333 control) {
        return control != null && Boolean.TRUE.equals(LOOK_WANTED.get(control));
    }

    public static void setLookControlHasWanted(class_1333 control, boolean wanted) {
        if (control != null) LOOK_WANTED.put(control, wanted);
    }

    // ---- 1.12.2 potion API (Potion/MobEffect + PotionEffect/MobEffectInstance + Holder<MobEffect>) ----

    private static class_6880 mobEffectHolder(class_1291 effect) {
        if (effect == null) return null;
        return class_7923.field_41174.method_47983(effect); // BuiltInRegistries.MOB_EFFECT.wrapAsHolder(effect)
    }

    /** 1.12.2 PotionEffect.getPotion() -> host MobEffectInstance.getEffect().value(). */
    public static class_1291 potionEffectType(class_1293 effect) {
        if (effect == null) return null;
        class_6880 holder = effect.method_5579(); // getEffect()
        if (holder == null) return null;
        Object value = holder.comp_349(); // Holder.value()
        return value instanceof class_1291 mobEffect ? mobEffect : null;
    }

    /** 1.12.2 EntityLivingBase.getActivePotionEffect(Potion) -> host getEffect(Holder<MobEffect>). */
    public static class_1293 livingGetPotionEffect(class_1309 living, class_1291 effect) {
        if (living == null || effect == null) return null;
        return living.method_6112(mobEffectHolder(effect)); // getEffect(Holder)
    }

    /** 1.12.2 EntityLivingBase.removePotionEffect(Potion) -> host removeEffect(Holder<MobEffect>) (void shape). */
    public static void livingRemovePotionEffect(class_1309 living, class_1291 effect) {
        if (living == null || effect == null) return;
        living.method_6016(mobEffectHolder(effect)); // removeEffect(Holder)
    }

    /** 1.12.2 EntityLivingBase.addPotionEffect(PotionEffect) (void) -> host addEffect(MobEffectInstance)Z. */
    public static void livingAddPotionEffect(class_1309 living, class_1293 effect) {
        if (living == null || effect == null) return;
        living.method_6092(effect); // addEffect(MobEffectInstance)
    }

    // 1.12.2 PotionEffect constructors take Potion (MobEffect); the host takes Holder<MobEffect>.
    // FabricLegacyMods.POTION_CONSTRUCTORS redirects `new PotionEffect(...)` to these static factories.

    public static class_1293 newPotionEffect(class_1291 effect, int duration) {
        return new class_1293(mobEffectHolder(effect), duration);
    }

    public static class_1293 newPotionEffect(class_1291 effect, int duration, int amplifier) {
        return new class_1293(mobEffectHolder(effect), duration, amplifier);
    }

    public static class_1293 newPotionEffect(class_1291 effect, int duration, int amplifier, boolean ambient) {
        return new class_1293(mobEffectHolder(effect), duration, amplifier, ambient, true);
    }

    public static class_1293 newPotionEffect(class_1291 effect, int duration, int amplifier, boolean ambient,
            boolean showParticles) {
        return new class_1293(mobEffectHolder(effect), duration, amplifier, ambient, showParticles);
    }

    // ---- 1.12.2 enchantment API (host enchantments are data-driven: no static registry lookup) ----

    /**
     * 1.12.2 Enchantment.getEnchantmentByLocation(String) returned a real Enchantment from the static
     * registry. The host has no static enchantment registry, so this returns an allocated Enchantment
     * proxy carrying the requested id; {@link #itemEnchantmentLevel} recognizes the proxy and reads the
     * level straight from the ItemStack's enchantment component (whose entries are Holder<Enchantment>s).
     */
    private static final Object UNSAFE;
    private static final Method ALLOCATE_INSTANCE;
    static {
        Object unsafe = null;
        Method allocate = null;
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field field = unsafeClass.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            unsafe = field.get(null);
            allocate = unsafeClass.getMethod("allocateInstance", Class.class);
        } catch (Throwable ignored) {
            // without Unsafe the lookup degrades to null, which legacy mods treat as "not present"
        }
        UNSAFE = unsafe;
        ALLOCATE_INSTANCE = allocate;
    }

    private static final Map<String, class_1887> ENCHANTMENT_PROXIES = new HashMap<>();
    private static final Map<Object, String> ENCHANTMENT_NAMES =
            Collections.synchronizedMap(new IdentityHashMap<>());

    public static class_1887 enchantmentByLocation(String location) {
        String name = normalizeEnchantmentName(location);
        if (name == null || UNSAFE == null || ALLOCATE_INSTANCE == null) return null;
        synchronized (ENCHANTMENT_PROXIES) {
            class_1887 existing = ENCHANTMENT_PROXIES.get(name);
            if (existing != null) return existing;
            try {
                class_1887 proxy = (class_1887) ALLOCATE_INSTANCE.invoke(UNSAFE, class_1887.class);
                ENCHANTMENT_PROXIES.put(name, proxy);
                ENCHANTMENT_NAMES.put(proxy, name);
                return proxy;
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    /** 1.12.2 EnchantmentHelper.getEnchantmentLevel(Enchantment, ItemStack) -> level from ItemEnchantments. */
    public static int itemEnchantmentLevel(class_1887 enchantment, class_1799 stack) {
        if (enchantment == null || stack == null) return 0;
        String wanted = ENCHANTMENT_NAMES.get(enchantment);
        if (wanted == null) return 0;
        try {
            class_9304 enchantments = stack.method_58657(); // getEnchantments()
            if (enchantments == null) return 0;
            for (Object rawHolder : enchantments.keySet()) {
                if (!(rawHolder instanceof class_6880 holder)) continue;
                Optional<?> key = holder.unwrapKey();
                if (key == null || key.isEmpty() || !(key.get() instanceof class_5321 resourceKey)) continue;
                class_2960 id = resourceKey.method_29177(); // location()
                if (id != null && wanted.equals(enchantmentPath(id.toString()))) {
                    return enchantments.getLevel(holder);
                }
            }
        } catch (Throwable ignored) {
            // malformed/legacy stack: treat as unenchanted
        }
        return 0;
    }

    private static String normalizeEnchantmentName(String location) {
        if (location == null) return null;
        String name = location.trim().toLowerCase(java.util.Locale.ROOT);
        if (name.isEmpty()) return null;
        return enchantmentPath(name);
    }

    private static String enchantmentPath(String id) {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    // ---- BlockState.getMaterial() (Material was removed from the host after 1.19.3) ----

    /** Maps a host block state's fluid state back to the legacy Material singleton. */
    public static Material blockStateMaterial(class_2680 state) {
        if (state == null) return Material.AIR;
        try {
            class_3610 fluid = state.method_26227(); // getFluidState()
            if (fluid != null && !fluid.method_15769()) { // !isEmpty()
                if (fluid.method_15767(class_3486.field_15517)) return Material.WATER; // FluidTags.WATER
                if (fluid.method_15767(class_3486.field_15518)) return Material.LAVA; // FluidTags.LAVA
                return Material.LIQUID;
            }
        } catch (Throwable ignored) {
            // fall through to the generic solid material
        }
        return Material.STONE;
    }

    // ---- Biome.getSpawnableList(MobCategory) (host exposes MobSpawnSettings instead) ----

    /** Legacy mods iterating biome spawn lists get an empty list instead of a missing-method error. */
    public static java.util.List<?> biomeGetMobs(class_1959 biome, class_1311 category) {
        return java.util.Collections.emptyList();
    }
}
