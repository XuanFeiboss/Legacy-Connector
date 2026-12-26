package net.minecraftforge.fml.common.network.simpleimpl;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraftforge.fml.relauncher.Side;

/**
 * Forge 1.12.2 {@code SimpleNetworkWrapper} shim (channel). Registering a message pairs a message
 * class with a handler and a side discriminator, then {@code sendTo*}/{@code reply} dispatch
 * in-memory on the server thread: the handler runs, its reply (if any) is routed back to the message
 * class's opposite-side handler. No actual bytes cross the wire yet — that bridge is the Fabric
 * networking port.
 */
public final class SimpleNetworkWrapper {
    private final String channelName;
    private final ConcurrentHashMap<Class<? extends IMessage>, Handler<?, ?>> handlers = new ConcurrentHashMap<>();
    private int nextDiscriminator = 0;

    /** One registered (message type, handler, side) binding. */
    private static final class Handler<REQ extends IMessage, REPLY extends IMessage> {
        final Class<REQ> messageType;
        final IMessageHandler<REQ, REPLY> handler;
        final Side side;
        final int discriminator;

        Handler(Class<REQ> messageType, IMessageHandler<REQ, REPLY> handler, Side side, int discriminator) {
            this.messageType = messageType;
            this.handler = handler;
            this.side = side;
            this.discriminator = discriminator;
        }
    }

    public SimpleNetworkWrapper(String channelName) {
        this.channelName = channelName == null || channelName.isEmpty() ? "legacyconnector" : channelName;
    }

    /** The channel name. */
    public String getChannelName() {
        return channelName;
    }

    /** Registers a message class with its handler, assigning the next discriminator id. */
    public <REQ extends IMessage, REPLY extends IMessage> SimpleNetworkWrapper registerMessage(
            Class<? extends IMessageHandler<REQ, REPLY>> handlerClass, Class<REQ> messageClass, int discriminator, Side side) {
        try {
            IMessageHandler<REQ, REPLY> handler = handlerClass.getDeclaredConstructor().newInstance();
            handlers.put(messageClass, new Handler<>(messageClass, handler, side, discriminator < 0 ? nextDiscriminator++ : discriminator));
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("Cannot instantiate message handler " + handlerClass.getName(), e);
        }
        return this;
    }

    /** Sends to everyone (server broadcast). */
    public void sendToAll(IMessage message) {
        dispatch(message, Side.CLIENT, null);
    }

    /** Sends to the server (client -> server). */
    public void sendToServer(IMessage message) {
        dispatch(message, Side.SERVER, null);
    }

    /** Sends to one player; the Fabric slice routes it in-memory to the server-side handler. */
    public void sendTo(IMessage message, Object player) {
        dispatch(message, Side.CLIENT, null);
    }

    /** Sends to every player tracking {@code entity}; in-memory on this slice. */
    public void sendToAllTracking(IMessage message, Object entity) {
        dispatch(message, Side.CLIENT, null);
    }

    /** Sends to every player in {@code dimension}; in-memory on this slice. */
    public void sendToDimension(IMessage message, Object dimensionType) {
        dispatch(message, Side.CLIENT, null);
    }

    /** Replies to a context (runs the opposite-side handler in-memory). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void reply(IMessage message, MessageContext context) {
        Handler handler = handlers.get(message.getClass());
        if (handler == null) return;
        IMessage reply = handler.handler.onMessage(message, new MessageContext(handler.side, null));
        if (reply != null) dispatch(reply, handler.side, null);
    }

    /** Runs the handler for {@code message} bound to {@code side}; a reply routes back. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void dispatch(IMessage message, Side side, Object replyTo) {
        Handler handler = handlers.get(message.getClass());
        if (handler == null || handler.side != side) return;
        IMessage reply = handler.handler.onMessage(message, new MessageContext(side, null));
        if (reply != null) {
            Handler opposite = handlers.get(reply.getClass());
            if (opposite != null) opposite.handler.onMessage(reply, new MessageContext(opposite.side, null));
        }
    }

    /** The message classes registered on this channel (for the lifecycle log). */
    public List<Class<? extends IMessage>> registeredMessages() {
        return new ArrayList<>(handlers.keySet());
    }
}