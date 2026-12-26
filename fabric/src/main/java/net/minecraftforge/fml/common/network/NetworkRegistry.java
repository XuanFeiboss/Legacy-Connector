package net.minecraftforge.fml.common.network;

import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;

/**
 * Forge 1.12.2 {@code NetworkRegistry} shim: the singleton that hands out simple channels.
 * {@code INSTANCE.newSimpleChannel(name)} returns a fresh {@link SimpleNetworkWrapper}.
 */
public final class NetworkRegistry {
    public static final NetworkRegistry INSTANCE = new NetworkRegistry();

    private NetworkRegistry() {}

    public SimpleNetworkWrapper newSimpleChannel(String name) {
        return new SimpleNetworkWrapper(name);
    }

    public SimpleNetworkWrapper newSimpleChannel(String name, String protocolVersion) {
        return new SimpleNetworkWrapper(name);
    }
}