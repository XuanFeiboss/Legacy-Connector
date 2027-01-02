package net.minecraft;

/**
 * COMPILE-ONLY STUB — never packaged into the jar (build_fabric.py skips {@code net/minecraft/} when
 * zipping; the Fabric host supplies the real class).
 *
 * <p>{@code net.minecraft.class_1297} is the Fabric intermediary name of Minecraft's Entity, stable across
 * 1.21.1 and 1.21.11. The Forge event shims declare their 1.12.2 signatures with this name
 * ({@code EntityJoinWorldEvent.getEntity()}) so the descriptors match what remapped 1.12.2 mod bytecode asks for.
 * {@code hooks.LegacyHooks} also calls the host methods below (intermediary ids identical on both hosts).</p>
 */
public class class_1297 {
    public void method_31472() {} // discard()

    public void method_5639(float seconds) {} // igniteForSeconds(float)

    public class_5819 method_59922() { // getRandom()
        return null;
    }

    public class_243 method_18798() { // getDeltaMovement()
        return null;
    }

    public void method_18800(double x, double y, double z) {} // setDeltaMovement(double, double, double)

    public void method_5814(double x, double y, double z) {} // setPos(double, double, double)

    public double method_23317() { // getX()
        return 0.0D;
    }

    public double method_23318() { // getY()
        return 0.0D;
    }

    public double method_23321() { // getZ()
        return 0.0D;
    }

    public class_1299 method_5864() { // getType()
        return null;
    }

}
