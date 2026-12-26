package net.minecraftforge.fml.common.network.simpleimpl;

import net.minecraftforge.fml.relauncher.Side;

/**
 * Forge 1.12.2 {@code MessageContext} shim. The Fabric slice has no real networking bridge yet, so
 * the context carries only the side and the handler's own reply; the player/sender accessors return
 * null (or a future stand-in).
 */
public final class MessageContext {
    private final Side side;
    private final Object reply;

    public MessageContext(Side side) {
        this(side, null);
    }

    public MessageContext(Side side, Object reply) {
        this.side = side;
        this.reply = reply;
    }

    /** The side the message arrived on. */
    public Side getSide() {
        return side;
    }

    /** The reply, when the wrapper's in-memory dispatch produced one. */
    public Object getReply() {
        return reply;
    }
}