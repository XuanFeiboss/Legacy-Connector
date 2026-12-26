package net.minecraftforge.fml.common.network.simpleimpl;

/** Forge 1.12.2 {@code IMessageHandler} shim: handles {@code REQ} on the receiving side. */
public interface IMessageHandler<REQ extends IMessage, REPLY extends IMessage> {
    /** Handles the message, optionally replying; null means no reply. */
    REPLY onMessage(REQ message, MessageContext context);
}