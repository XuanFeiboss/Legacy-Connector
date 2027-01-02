package net.minecraftforge.client.event;

import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code ClientChatEvent} shim (type only: fired when the client sends a chat message). */
@Cancelable
public class ClientChatEvent extends Event {
    private final String message;

    public ClientChatEvent(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
