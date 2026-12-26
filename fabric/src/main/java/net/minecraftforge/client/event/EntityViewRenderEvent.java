package net.minecraftforge.client.event;

import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code EntityViewRenderEvent} shim: the client-side fog/render events a legacy mod
 * subscribes to (Clear Water's {@code FogDensity} handler). The translation layer never posts it on a
 * dedicated server; the class exists so remapped handler signatures resolve and the handler scans.
 *
 * <p>Descriptors use Fabric intermediary names stable across 1.21.1 and 1.21.11: {@code class_1297} =
 * Entity, {@code class_2680} = IBlockState (BlockState).</p>
 */
public abstract class EntityViewRenderEvent extends Event {
    private final Object renderer;
    private final net.minecraft.class_1297 entity;
    private final net.minecraft.class_2680 state;
    private final double renderPartialTicks;

    protected EntityViewRenderEvent(Object renderer, net.minecraft.class_1297 entity, net.minecraft.class_2680 state,
            double renderPartialTicks) {
        this.renderer = renderer;
        this.entity = entity;
        this.state = state;
        this.renderPartialTicks = renderPartialTicks;
    }

    public Object getRenderer() {
        return renderer;
    }

    public net.minecraft.class_1297 getEntity() {
        return entity;
    }

    public net.minecraft.class_2680 getState() {
        return state;
    }

    public double getRenderPartialTicks() {
        return renderPartialTicks;
    }

    /** Fired while the fog colour/density of the current view is computed; canceling keeps the defaults. */
    @Cancelable
    public static class FogDensity extends EntityViewRenderEvent {
        private float density;

        public FogDensity(Object renderer, net.minecraft.class_1297 entity, net.minecraft.class_2680 state,
                double renderPartialTicks, float density) {
            super(renderer, entity, state, renderPartialTicks);
            this.density = density;
        }

        public float getDensity() {
            return density;
        }

        public void setDensity(float density) {
            this.density = density;
        }
    }
}
