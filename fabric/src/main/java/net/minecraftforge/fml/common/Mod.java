package net.minecraftforge.fml.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Forge 1.12.2 {@code @Mod} shim of the Fabric host: legacy Forge mod classes keep their annotation
 * reference ({@code net/minecraftforge/fml/common/Mod}) and the lifecycle finds them by it.
 * The full Forge 1.12.2 annotation surface is declared (modid, name, version, mcversion, accepted versions,
 * dependencies, canBeDeactivated, ...) so annotation readers of real mods find every element; the host reads
 * modid, name, version, mcversion plus the nested annotations used on handler methods, instance and proxy fields.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Mod {
    String modid();

    String name() default "";

    String version() default "1.0";

    String mcversion() default "";

    String acceptableRemoteVersions() default "";

    /** Versions range the mod accepts in mcmod.info terms, e.g. {@code "[1.12]"}; read by mod listings only. */
    String acceptedMinecraftVersions() default "";

    String certificateFingerprint() default "";

    String updateJSON() default "";

    String guiFactory() default "";

    String dependencies() default "";

    String customProperties() default "";

    /** Forge 1.12.2 element: the mod may be disabled from the mod list; the host records it (FMLModDisabledEvent is delivered if disabled). */
    boolean canBeDeactivated() default false;

    boolean clientSideOnly() default false;

    boolean serverSideOnly() default false;

    /** Marks a lifecycle handler method (one parameter: an FML state event). */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @interface EventHandler {}

    /** Marks a static no-arg method Forge calls to build the mod instance (instead of the constructor); the host supports it. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @interface InstanceFactory {}

    /**
     * Marks a field Forge fills with the mod instance; when the field type is {@code String} the field
     * receives the mod id instead (Forge 1.12.2 {@code @Mod.Instance} semantics).
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.FIELD)
    @interface Instance {}

    /** Marks a class whose static {@code @SubscribeEvent} methods the host registers on the main event bus. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface EventBusSubscriber {
        String modid() default "";

        net.minecraftforge.fml.relauncher.Side[] value() default {
                net.minecraftforge.fml.relauncher.Side.CLIENT, net.minecraftforge.fml.relauncher.Side.SERVER};
    }
}