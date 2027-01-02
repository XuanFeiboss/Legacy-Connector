package net.minecraft.world;

/** 1.21.11 removed InteractionResultHolder (folded into InteractionResult); legacy mods still use it. */
public class InteractionResultHolder<T> {
    private final net.minecraft.class_1269 result;
    private final T object;

    public InteractionResultHolder(net.minecraft.class_1269 result, T object) {
        this.result = result;
        this.object = object;
    }

    public net.minecraft.class_1269 getResult() {
        return result;
    }

    public T getObject() {
        return object;
    }

    public static <T> InteractionResultHolder<T> success(T object) {
        return new InteractionResultHolder<>(net.minecraft.class_1269.field_5812, object);
    }

    public static <T> InteractionResultHolder<T> consume(T object) {
        return new InteractionResultHolder<>(net.minecraft.class_1269.field_5812, object);
    }

    public static <T> InteractionResultHolder<T> pass(T object) {
        return new InteractionResultHolder<>(net.minecraft.class_1269.field_21466, object);
    }

    public static <T> InteractionResultHolder<T> fail(T object) {
        return new InteractionResultHolder<>(net.minecraft.class_1269.field_5811, object);
    }
}
