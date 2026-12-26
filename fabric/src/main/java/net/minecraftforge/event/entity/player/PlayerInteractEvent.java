package net.minecraftforge.event.entity.player;

import net.minecraft.class_1657;
import net.minecraft.class_1799;
import net.minecraftforge.fml.common.eventhandler.Cancelable;

/**
 * Forge 1.12.2 {@code PlayerInteractEvent} shim: right-click with an item held (the event Better Than
 * Mending subscribes to for its mending-repair packet). Type only on the server: the host does not post it.
 */
@Cancelable
public class PlayerInteractEvent extends PlayerEvent {
    private final class_1799 itemStack;

    public PlayerInteractEvent() {
        this(null, null);
    }

    public PlayerInteractEvent(class_1657 player, class_1799 itemStack) {
        super(player);
        this.itemStack = itemStack;
    }

    /** The item stack in the player's hand when the interaction happened. */
    public class_1799 getItemStack() {
        return itemStack;
    }

    /** Forge 1.12.2 {@code PlayerInteractEvent.RightClickItem}: right-clicking while holding an item. */
    @Cancelable
    public static class RightClickItem extends PlayerInteractEvent {
        public RightClickItem() {
            super();
        }

        public RightClickItem(class_1657 player, class_1799 itemStack) {
            super(player, itemStack);
        }
    }
}