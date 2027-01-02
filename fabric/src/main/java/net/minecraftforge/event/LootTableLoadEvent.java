package net.minecraftforge.event;

import net.minecraftforge.fml.common.eventhandler.Event;

/** Forge 1.12.2 {@code LootTableLoadEvent} shim (type only; the host does not post loot table events). */
public class LootTableLoadEvent extends Event {
    private final String name;
    private final Object table;

    public LootTableLoadEvent(String name, Object table) {
        this.name = name;
        this.table = table;
    }

    public String getName() {
        return name;
    }

    public Object getTable() {
        return table;
    }
}
