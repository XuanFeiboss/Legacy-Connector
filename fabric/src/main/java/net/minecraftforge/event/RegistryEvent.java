package net.minecraftforge.event;

import net.minecraftforge.fml.common.ModContainer;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.IForgeRegistryEntry;

/**
 * Forge 1.12.2 {@code RegistryEvent} shim: the event type whose {@code Register<T>} subclass
 * {@code @Mod.EventBusSubscriber} classes listen to ({@code public static void onRegister(RegistryEvent.Register<Block> e)}).
 * Having the class makes those handler signatures resolve when the lifecycle scans the mod; posting
 * these events with real registry contents belongs to the stand-in layer.
 */
public class RegistryEvent<T extends IForgeRegistryEntry<T>> extends Event {
    private RegistryEvent() {}

    /** Posted for each registry when Forge fills it; carries the registry being registered into. */
    public static class Register<T extends IForgeRegistryEntry<T>> extends RegistryEvent<T> {
        private final IForgeRegistry<T> registry;
        private ModContainer modContainer;

        public Register(IForgeRegistry<T> registry) {
            this.registry = registry;
        }

        public IForgeRegistry<T> getRegistry() {
            return registry;
        }

        /** Forge 1.12.2 records which mod's registration pass this is (called by the registry, not by mods). */
        public void setModContainer(ModContainer container) {
            this.modContainer = container;
        }

        public ModContainer getModContainer() {
            return modContainer;
        }
    }
}