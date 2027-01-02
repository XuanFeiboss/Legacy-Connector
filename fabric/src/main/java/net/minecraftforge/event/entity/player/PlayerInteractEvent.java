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

    @Cancelable
    public static class RightClickBlock extends PlayerInteractEvent {
        private final net.minecraft.class_2338 pos;

        public RightClickBlock() {
            this(null, null, null);
        }

        public RightClickBlock(class_1657 player, net.minecraft.class_2338 pos, class_1799 itemStack) {
            super(player, itemStack);
            this.pos = pos;
        }

        public net.minecraft.class_2338 getPos() {
            return pos;
        }
    }

    @Cancelable
    public static class LeftClickBlock extends PlayerInteractEvent {
        private final net.minecraft.class_2338 pos;

        public LeftClickBlock() {
            this(null, null, null);
        }

        public LeftClickBlock(class_1657 player, net.minecraft.class_2338 pos, class_1799 itemStack) {
            super(player, itemStack);
            this.pos = pos;
        }

        public net.minecraft.class_2338 getPos() {
            return pos;
        }
    }

    @Cancelable
    public static class LeftClickEmpty extends PlayerInteractEvent {
        public LeftClickEmpty() {
            super();
        }

        public LeftClickEmpty(class_1657 player, class_1799 itemStack) {
            super(player, itemStack);
        }
    }

    @Cancelable
    public static class EntityInteract extends PlayerInteractEvent {
        private final net.minecraft.class_1297 target;

        public EntityInteract() {
            this(null, null, null);
        }

        public EntityInteract(class_1657 player, class_1799 itemStack, net.minecraft.class_1297 target) {
            super(player, itemStack);
            this.target = target;
        }

        public net.minecraft.class_1297 getTarget() {
            return target;
        }
    }

    @Cancelable
    public static class EntityInteractSpecific extends EntityInteract {
        public EntityInteractSpecific() {
            super();
        }

        public EntityInteractSpecific(class_1657 player, class_1799 itemStack, net.minecraft.class_1297 target) {
            super(player, itemStack, target);
        }
    }
}