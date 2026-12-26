package net.minecraftforge.fml.common;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Forge 1.12.2 {@code @SidedProxy}: the host field-injects an instance of {@code serverSide()} (dedicated server)
 * or {@code clientSide()} (client) into a field of the {@code @Mod} class before preInit.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface SidedProxy {
    String clientSide() default "";

    String serverSide() default "";

    String modId() default "";
}
