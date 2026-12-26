package net.minecraftforge.fml.common;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraftforge.common.ForgeVersion;
import net.minecraftforge.fml.relauncher.Side;
import org.kylebeep.legacyconnector.fabric.FabricLegacyMods;

/**
 * Forge 1.12.2 {@code Loader} shim: what a legacy mod asks about the mod set at startup
 * ({@code Loader.isModLoaded("othermod")}, {@code Loader.instance()}, {@code Loader.isDedicatedServer()}).
 *
 * <p>A mod id counts as loaded when Fabric Loader loaded a mod with that id, when one of the legacy Forge
 * jars the translation layer serves this launch has that id, or when it is {@code minecraft} /
 * {@code forge} (Forge 1.12.2 reports both as loaded).</p>
 */
public class Loader {
    private static final Loader INSTANCE = new Loader();

    private Loader() {}

    public static Loader instance() {
        return INSTANCE;
    }

    /** True when the given mod id is present (Fabric mod, served legacy mod, minecraft or forge). */
    public static boolean isModLoaded(String modid) {
        if (modid == null || modid.isEmpty()) return false;
        if (modid.equals("minecraft") || modid.equals("forge")) return true;
        try {
            if (FabricLoader.getInstance().isModLoaded(modid)) return true;
        } catch (RuntimeException ignored) {
            // malformed id or loader not ready: fall through to the served legacy list
        }
        for (FabricLegacyMods.Served served : FabricLegacyMods.served()) {
            if (served.mod().modId().equals(modid)) return true;
        }
        return false;
    }

    /** True when this process is a dedicated server (Forge 1.12.2 semantics). */
    public static boolean isDedicatedServer() {
        return FMLCommonHandler.instance().getSide() == Side.SERVER;
    }

    /** 1.12.2 {@code getIndexedModList()}: every loaded mod keyed by mod id (minecraft, forge, Fabric mods, served legacy mods). */
    public Map<String, ModContainer> getIndexedModList() {
        Map<String, ModContainer> out = new LinkedHashMap<>();
        out.put("minecraft", new ShimModContainer("minecraft", "Minecraft", hostVersion(), null));
        out.put("forge", new ShimModContainer("forge", "Forge", ForgeVersion.version, null));
        try {
            for (net.fabricmc.loader.api.ModContainer fabricMod : FabricLoader.getInstance().getAllMods()) {
                net.fabricmc.loader.api.metadata.ModMetadata md = fabricMod.getMetadata();
                out.put(md.getId(), new ShimModContainer(md.getId(), md.getName(), md.getVersion().getFriendlyString(), null));
            }
        } catch (RuntimeException ignored) {
            // loader not ready: minecraft, forge and the served legacy mods still answer
        }
        for (FabricLegacyMods.Served served : FabricLegacyMods.served()) {
            FabricLegacyMods.LegacyMod mod = served.mod();
            out.put(mod.modId(), new ShimModContainer(mod.modId(), mod.name(), mod.version(), null));
        }
        return out;
    }

    /** 1.12.2 {@code getActiveModList()}: every loaded mod, in indexed order. */
    public List<ModContainer> getActiveModList() {
        return new ArrayList<>(getIndexedModList().values());
    }

    /** The container for {@code modid}, or null when no such mod is loaded. */
    public ModContainer getModContainer(String modid) {
        return modid == null ? null : getIndexedModList().get(modid);
    }

    /** The Minecraft version of the host this jar was built for, read from {@code legacyconnector/fabric/host.txt}. */
    private static String hostVersion() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Loader.class.getResourceAsStream("/legacyconnector/fabric/host.txt"), StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            if (line != null && !line.isBlank()) return line.trim();
        } catch (Exception ignored) {
            // fall through to the placeholder
        }
        return "unknown";
    }

    /** Immutable {@link ModContainer} backed by plain strings. */
    private static final class ShimModContainer implements ModContainer {
        private final String modId;
        private final String name;
        private final String version;
        private final Object mod;
        private final ModMetadata metadata;

        ShimModContainer(String modId, String name, String version, Object mod) {
            this.modId = modId == null ? "" : modId;
            this.name = name == null ? this.modId : name;
            this.version = version == null ? "" : version;
            this.mod = mod;
            this.metadata = new ModMetadata();
            this.metadata.setModId(this.modId);
            this.metadata.setName(this.name);
            this.metadata.setVersion(this.version);
        }

        @Override
        public String getModId() {
            return modId;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getVersion() {
            return version;
        }

        @Override
        public Object getMod() {
            return mod;
        }

        @Override
        public ModMetadata getMetadata() {
            return metadata;
        }
    }
}