package net.minecraftforge.fml.common.network.simpleimpl;

/**
 * Forge 1.12.2 {@code IMessage} shim: the payload a {@link SimpleNetworkWrapper} routes. The buffer
 * is typed {@code Object} (the real {@code PacketBuffer} is a Minecraft class the stand-ins supply);
 * the in-memory dispatcher of this slice never calls {@code fromBytes}/{@code toBytes}.
 */
public interface IMessage {
    /** Decodes this message from {@code buffer}; returns this. */
    default IMessage fromBytes(Object buffer) {
        return this;
    }

    /** Encodes this message into {@code buffer}. */
    default void toBytes(Object buffer) {}
}