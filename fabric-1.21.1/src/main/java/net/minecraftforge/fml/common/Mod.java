package net.minecraftforge.fml.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Forge 1.12.2 {@code @Mod} shim of the Fabric host: legacy Forge mod classes keep their annotation
 * reference ({@code net/minecraftforge/fml/common/Mod}) and the lifecycle finds them by it.
 * Only the elements the host reads (modid, name, version, mcversion) plus the nested annotations used
 * on handler methods are provided.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Mod {
    String modid();

    String name() default "";

    String version() default "1.0";

    String mcversion() default "";

    String acceptableRemoteVersions() default "";

    boolean clientSideOnly() default false;

    boolean serverSideOnly() default false;

    /** Marks a lifecycle handler method (one parameter: an FML state event). */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @interface EventHandler {}

    /** Marks a constructor Forge should use to build a mod instance (not used by the host yet). */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.CONSTRUCTOR)
    @interface InstanceFactory {}

    /** Marks a class whose static {@code @SubscribeEvent} methods the host registers on the main event bus. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface EventBusSubscriber {
        String modid() default "";

        net.minecraftforge.fml.relauncher.Side[] value() default {
                net.minecraftforge.fml.relauncher.Side.CLIENT, net.minecraftforge.fml.relauncher.Side.SERVER};
    }
}