package net.minecraftforge.fml.common.gameevent;

import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Forge 1.12.2 {@code TickEvent} shim: the tick event class hierarchy a legacy mod's handlers take by
 * parameter ({@code TickEvent.ServerTickEvent}, {@code TickEvent.PlayerTickEvent}, ...). The class and
 * its {@code phase} / {@code type} fields are the real 1.12.2 shape; the Minecraft-typed payload fields
 * ({@code player}, {@code world}) are left out until the stand-in layer exists, so these signatures
 * resolve at class scan time without the game types. The layer does not post tick events.
 */
public class TickEvent extends Event {
    public enum Type {
        WORLD,
        PLAYER,
        CLIENT,
        SERVER,
        RENDER
    }

    public enum Phase {
        START,
        END
    }

    public final Type type;
    public final Phase phase;

    public TickEvent(Type type, Phase phase) {
        this.type = type;
        this.phase = phase;
    }

    public static class ServerTickEvent extends TickEvent {
        public ServerTickEvent(Phase phase) {
            super(Type.SERVER, phase);
        }
    }

    public static class ClientTickEvent extends TickEvent {
        public ClientTickEvent(Phase phase) {
            super(Type.CLIENT, phase);
        }
    }

    public static class PlayerTickEvent extends TickEvent {
        public PlayerTickEvent(Phase phase) {
            super(Type.PLAYER, phase);
        }
    }

    public static class WorldTickEvent extends TickEvent {
        public WorldTickEvent(Phase phase) {
            super(Type.WORLD, phase);
        }
    }

    public static class RenderTickEvent extends TickEvent {
        /** Render partial ticks for this frame (Forge 1.12.2 exposes it as a public field). */
        public final float renderTickTime;

        public RenderTickEvent(float renderTickTime) {
            super(Type.RENDER, Phase.START);
            this.renderTickTime = renderTickTime;
        }
    }
}