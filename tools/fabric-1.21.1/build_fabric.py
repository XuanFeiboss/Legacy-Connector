#!/usr/bin/env python3
"""Builds the Fabric 1.21.1 jar of the Legacy Connector translation layer.

Output: fabric-1.21.1/build/legacyconnector-fabric-1.21.1-0.1.0.jar

What it does
  1. Downloads (once, cached under build/fabric-1.21.1/cache):
       - fabric-loader 0.20.1 (compile-time API of PreLaunchEntrypoint),
       - Mojang's 1.21.1 client mappings (official name -> Mojang name),
       - Yarn's 1.21.1 mergedv2 mappings (official -> intermediary -> named).
  2. Joins Mojang's client mappings with Yarn's merged mappings on the official name and writes the
     1.21.1 Mojang -> intermediary class table to build/fabric-1.21.1/generated-resources/
     legacyconnector/fabric/1.21.1-intermediary.tsv. The table is derived, generated at build time
     and never committed.
  3. Compiles the host-independent rule package (loader/.../loader/rule + LegacyVersion), the Fabric
     1.21.1 mod sources (fabric-1.21.1/src/main/java) against fabric-loader.
  4. Assembles the jar: classes + fabric.mod.json + the rule tables ClassRuleSources reads + the
     generated name table.
  5. Runs org.kylebeep.legacyconnector.fabric.Fabric1211SelfCheck from the jar.

Usage: python3 tools/fabric-1.21.1/build_fabric.py
Java 21 is taken from $JAVA_HOME/bin (fallback: javac/java on PATH).
"""
from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import sys
import urllib.request
import zipfile
from pathlib import Path

MC_VERSION = "1.21.1"
FABRIC_LOADER_VERSION = "0.20.1"
MOD_VERSION = "1.21.1-0.1.0"
MOD_ID = "legacyconnector-fabric"

LOADER_URL = (
    f"https://maven.fabricmc.net/net/fabricmc/fabric-loader/{FABRIC_LOADER_VERSION}/"
    f"fabric-loader-{FABRIC_LOADER_VERSION}.jar"
)
VERSION_MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
YARN_METADATA_URL = "https://maven.fabricmc.net/net/fabricmc/yarn/maven-metadata.xml"

# The tables ClassRuleSources.loadAll() reads (keep in step with that class).
RULE_TABLES = [
    "legacy/1.4.7/notch.txt",
    "legacy/1.5.2/notch.txt",
    "legacy/1.6.4/notch.txt",
    "legacy/1.7.10/notch.txt",
    "legacy/1.12.2/notch.txt",
    "forward/1.4.7/flat-names.tsv",
    "forward/1.4.7/class-renames.tsv",
    "forward/1.5.2/class-renames.tsv",
    "forward/1.6.4/class-renames.tsv",
    "forward/1.8.9/class-renames.tsv",
    "forward/1.9-1.10/class-renames.tsv",
    "forward/1.9.4/class-renames.tsv",
    "forward/1.10.2/class-renames.tsv",
    "forward/1.11.2/class-renames.tsv",
    "forward/1.12.2/mc-classes.tsv",
    "forward/1.13.2/mc-classes.tsv",
    "forward/1.14.4/mc-classes.tsv",
    "forward/1.15.2/mc-classes.tsv",
    "forward/1.16.5/mc-classes.tsv",
    "forward/1.17.1/mc-classes.tsv",
    "forward/1.18.2/mc-classes.tsv",
    "forward/1.19.2/mc-classes.tsv",
    "forward/1.20.1/mc-classes.tsv",
]

# Member-level tables (read by Fabric1211Members, not ClassRuleSources).
MEMBER_TABLES = [
    "forward/1.12.2/srg-mojang.tsv",
]

JAVA_HOME = os.environ.get("JAVA_HOME")


def java_tool(name: str) -> str:
    if JAVA_HOME:
        cand = Path(JAVA_HOME) / "bin" / (name + ".exe" if os.name == "nt" else name)
        if cand.exists():
            return str(cand)
    found = shutil.which(name)
    if not found:
        sys.exit(f"error: cannot find {name}; set JAVA_HOME to a JDK 21")
    return found


def fetch(url: str, dest: Path, timeout: int = 120) -> None:
    if dest.exists() and dest.stat().st_size > 0:
        return
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_name(dest.name + ".part")
    req = urllib.request.Request(url, headers={"User-Agent": "legacyconnector-fabric-build/1"})
    with urllib.request.urlopen(req, timeout=timeout) as resp, open(tmp, "wb") as out:
        shutil.copyfileobj(resp, out)
    tmp.replace(dest)


def resolve_client_mappings_url() -> str:
    with urllib.request.urlopen(VERSION_MANIFEST_URL, timeout=60) as resp:
        import json

        manifest = json.load(resp)
    entry = next(v for v in manifest["versions"] if v["id"] == MC_VERSION)
    with urllib.request.urlopen(entry["url"], timeout=60) as resp:
        import json

        version = json.load(resp)
    return version["downloads"]["client_mappings"]["url"]


def resolve_yarn_version() -> str:
    with urllib.request.urlopen(YARN_METADATA_URL, timeout=60) as resp:
        text = resp.read().decode("utf-8")
    builds = [(int(m.group(1)), m.group(0)) for m in re.finditer(rf"{re.escape(MC_VERSION)}\+build\.(\d+)", text)]
    if not builds:
        sys.exit(f"error: no Yarn build for {MC_VERSION} in {YARN_METADATA_URL}")
    return max(builds)[1]


def parse_client_mappings(path: Path) -> dict[str, str]:
    """official (obfuscated) internal name -> Mojang internal name, classes only."""
    obf_to_mojang: dict[str, str] = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if line.startswith("#") or not line.endswith(":") or " -> " not in line:
                continue
            mojang, obf = line[:-1].rsplit(" -> ", 1)
            obf_to_mojang[obf.strip().replace(".", "/")] = mojang.strip().replace(".", "/")
    return obf_to_mojang


def parse_yarn_classes(tiny: str) -> list[tuple[str, str]]:
    """(official, intermediary) class pairs from a yarn mergedv2 tiny."""
    pairs = []
    for line in tiny.split("\n"):
        if line.startswith("c\t"):
            parts = line.split("\t")
            if len(parts) >= 3:
                pairs.append((parts[1], parts[2]))
    return pairs


def write_intermediary_table(
    obf_to_mojang: dict[str, str],
    yarn_classes: list[tuple[str, str]],
    dest: Path,
    yarn_version: str,
) -> int:
    pairs: dict[str, str] = {}
    missing = 0
    for official, intermediary in yarn_classes:
        mojang = obf_to_mojang.get(official)
        if mojang is None:
            missing += 1
            continue
        previous = pairs.get(mojang)
        if previous is not None and previous != intermediary:
            sys.exit(f"error: conflicting intermediary names for {mojang}: {previous} vs {intermediary}")
        pairs[mojang] = intermediary
    if pairs.get("net/minecraft/world/level/block/Block") != "net/minecraft/class_2248":
        sys.exit("error: joined table fails the Block -> class_2248 sanity check")
    dest.parent.mkdir(parents=True, exist_ok=True)
    with open(dest, "w", encoding="utf-8", newline="\n") as f:
        f.write("# Minecraft 1.21.1 Mojang official name\tFabric intermediary name (generated at build time, do not edit)\n")
        f.write(f"# joined on the official name from Mojang client mappings {MC_VERSION} and Yarn {yarn_version} mergedv2\n")
        for mojang in sorted(pairs):
            f.write(f"{mojang}\t{pairs[mojang]}\n")
    print(f"name table: {len(pairs)} classes (yarn classes without a Mojang name: {missing})")
    return len(pairs)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[2])
    args = ap.parse_args()
    repo: Path = args.repo
    build = repo / "build" / "fabric-1.21.1"
    cache = build / "cache"
    generated = build / "generated-resources"
    classes = build / "classes"
    out_jar = repo / "fabric-1.21.1" / "build" / f"{MOD_ID}-{MOD_VERSION}.jar"

    # 1. inputs
    loader_jar = cache / f"fabric-loader-{FABRIC_LOADER_VERSION}.jar"
    fetch(LOADER_URL, loader_jar)
    client_txt = cache / f"client-mappings-{MC_VERSION}.txt"
    if not client_txt.exists():
        fetch(resolve_client_mappings_url(), client_txt, timeout=180)
    yarn_version = resolve_yarn_version()
    yarn_jar = cache / f"yarn-mergedv2-{yarn_version}.jar"
    if not yarn_jar.exists():
        fetch(f"https://maven.fabricmc.net/net/fabricmc/yarn/{yarn_version}/yarn-{yarn_version}-mergedv2.jar", yarn_jar)
    with zipfile.ZipFile(yarn_jar) as z:
        yarn_tiny = z.read("mappings/mappings.tiny").decode("utf-8")

    # 2. Mojang -> intermediary table
    for old in generated.rglob("*"):
        if old.is_file():
            old.unlink()
    table = generated / "legacyconnector" / "fabric" / f"{MC_VERSION}-intermediary.tsv"
    write_intermediary_table(parse_client_mappings(client_txt), parse_yarn_classes(yarn_tiny), table, yarn_version)

    # 2b. Mojang -> intermediary member table (member-name translation leg), from the same inputs
    member_table = generated / "legacyconnector" / "fabric" / f"{MC_VERSION}-intermediary-members.tsv"
    subprocess.run(
        [
            sys.executable,
            str(repo / "tools" / "compat" / "mojang_intermediary.py"),
            str(client_txt),
            str(yarn_jar),
            str(member_table),
        ],
        check=True,
    )

    # 3. compile
    rule_dir = repo / "loader" / "src" / "main" / "java" / "org" / "kylebeep" / "legacyconnector" / "loader" / "rule"
    legacy_version = rule_dir.parent / "LegacyVersion.java"
    fabric_src = repo / "fabric-1.21.1" / "src" / "main" / "java"
    sources = sorted(rule_dir.glob("*.java")) + [legacy_version] + sorted(fabric_src.rglob("*.java"))
    if classes.exists():
        shutil.rmtree(classes)
    classes.mkdir(parents=True)
    cmd = [
        java_tool("javac"),
        "--release",
        "21",
        "-encoding",
        "UTF-8",
        "-cp",
        str(loader_jar),
        "-d",
        str(classes),
        *map(str, sources),
    ]
    print("javac:", len(sources), "sources")
    subprocess.run(cmd, check=True)

    # 4. resources + jar
    res = generated
    fabric_res = repo / "fabric-1.21.1" / "src" / "main" / "resources"
    shutil.copyfile(fabric_res / "fabric.mod.json", res / "fabric.mod.json")
    rule_res = repo / "loader" / "src" / "main" / "resources" / "legacyconnector"
    for rel in RULE_TABLES + MEMBER_TABLES:
        src = rule_res / rel
        dst = res / "legacyconnector" / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)

    out_jar.parent.mkdir(parents=True, exist_ok=True)
    if out_jar.exists():
        out_jar.unlink()
    with zipfile.ZipFile(out_jar, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr(
            "META-INF/MANIFEST.MF",
            "Manifest-Version: 1.0\r\nCreated-By: legacyconnector fabric-1.21.1 build\r\n\r\n",
        )
        for root in (classes, res):
            for path in sorted(p for p in root.rglob("*") if p.is_file()):
                z.write(path, path.relative_to(root).as_posix())
    print("jar:", out_jar.relative_to(repo), f"({out_jar.stat().st_size / 1024:.0f} KiB)")

    # 5. self-check from the jar classpath
    subprocess.run(
        [
            java_tool("java"),
            "-cp",
            str(out_jar),
            "org.kylebeep.legacyconnector.fabric.Fabric1211SelfCheck",
        ],
        check=True,
    )

    # 6. demo legacy mod jars for the real Fabric server smoke test
    demo_out = repo / "fabric-1.21.1" / "build" / "demo-mods"
    if demo_out.exists():
        shutil.rmtree(demo_out)
    for demo in DEMOS:
        build_demo_mod(demo, repo / "build" / "fabric-1.21.1" / "demo-src" / demo["modid"], demo_out)
    return 0


DEMOS = [
    {
        "jar": "legacy-demo-block-1.20.1.jar",
        "modid": "legacydemoblock",
        "name": "Legacy Demo Block (1.20.1)",
        "mcversion": "1.20.1",
        "stubs": {
            "net/minecraft/world/level/block/Block.java": (
                "package net.minecraft.world.level.block;\npublic class Block {}\n"
            )
        },
        "sources": {
            "demo/LegacyProbe.java": (
                "package demo;\n"
                "import net.minecraft.world.level.block.Block;\n"
                "public class LegacyProbe {\n"
                "    public static String blockClassName() {\n"
                "        return Block.class.getName();\n"
                "    }\n"
                "}\n"
            )
        },
        "probe": "demo.LegacyProbe#blockClassName",
    },
    {
        # 1.15.2 -> 1.16.5 rename (UseOnContext moved into world/item/context) -> intermediary class_1838; a server-side class
        "jar": "legacy-demo-context-1.15.2.jar",
        "modid": "legacydemocontext",
        "name": "Legacy Demo Context (1.15.2)",
        "mcversion": "1.15.2",
        "stubs": {
            "net/minecraft/world/item/UseOnContext.java": (
                "package net.minecraft.world.item;\npublic class UseOnContext {}\n"
            )
        },
        "sources": {
            "demo/old/OldContextProbe.java": (
                "package demo.old;\n"
                "import net.minecraft.world.item.UseOnContext;\n"
                "public class OldContextProbe {\n"
                "    public static String contextClassName() {\n"
                "        return UseOnContext.class.getName();\n"
                "    }\n"
                "}\n"
            )
        },
        "probe": "demo.old.OldContextProbe#contextClassName",
    },
    {
        # 1.12.2 -> 1.14.4 flattening + MCP->Mojang (ItemStack keeps its name, moves package) -> intermediary class_1799
        "jar": "legacy-demo-item-1.12.2.jar",
        "modid": "legacydemoitem",
        "name": "Legacy Demo Item (1.12.2)",
        "mcversion": "1.12.2",
        "stubs": {
            "net/minecraft/item/ItemStack.java": (
                "package net.minecraft.item;\npublic class ItemStack {}\n"
            )
        },
        "sources": {
            "demo/item/ItemProbe.java": (
                "package demo.item;\n"
                "import net.minecraft.item.ItemStack;\n"
                "public class ItemProbe {\n"
                "    public static String itemStackClassName() {\n"
                "        return ItemStack.class.getName();\n"
                "    }\n"
                "}\n"
            )
        },
        "probe": "demo.item.ItemProbe#itemStackClassName",
    },
    {
        # 1.12.2 member-name translation: a real call to MathHelper.func_76128_c (floor) whose Methodref name
        # is rewritten func_76128_c -> method_15357 and whose owner is rewritten MathHelper -> class_3532; the
        # probe calls it, so a failed translation surfaces as NoSuchMethodError instead of floor(2.9)=2.
        "jar": "legacy-demo-member-1.12.2.jar",
        "modid": "legacydemomember",
        "name": "Legacy Demo Member (1.12.2)",
        "mcversion": "1.12.2",
        "stubs": {
            "net/minecraft/util/math/MathHelper.java": (
                "package net.minecraft.util.math;\n"
                "public class MathHelper {\n"
                "    public static int func_76128_c(double value) { return (int) Math.floor(value); }\n"
                "}\n"
            )
        },
        "sources": {
            "demo/member/MemberProbe.java": (
                "package demo.member;\n"
                "import net.minecraft.util.math.MathHelper;\n"
                "public class MemberProbe {\n"
                "    public static String floorOf() {\n"
                "        return \"floor(2.9)=\" + MathHelper.func_76128_c(2.9);\n"
                "    }\n"
                "}\n"
            )
        },
        "probe": "demo.member.MemberProbe#floorOf",
    },
    {
        # 1.12.2 Forge-style mod: @Mod + @Mod.EventHandler(preInit/init/postInit), @SidedProxy, @Mod.EventBusSubscriber,
        # and the event bus (MinecraftForge.EVENT_BUS.register/post + @SubscribeEvent(priority)) against the Fabric host's shims
        "jar": "legacy-demo-forge-1.12.2.jar",
        "modid": "forgedemo",
        "name": "Legacy Forge Demo",
        "mcversion": "1.12.2",
        "stubs": {
            "net/minecraftforge/fml/common/Mod.java": (
                "package net.minecraftforge.fml.common;\n"
                "import java.lang.annotation.*;\n"
                "@Retention(RetentionPolicy.RUNTIME) @Target(ElementType.TYPE)\n"
                "public @interface Mod {\n"
                "    String modid();\n"
                "    String name() default \"\";\n"
                "    String version() default \"1.0\";\n"
                "    String mcversion() default \"\";\n"
                "    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.METHOD) @interface EventHandler {}\n"
                "    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.TYPE) @interface EventBusSubscriber { String modid() default \"\"; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/ModMetadata.java": (
                "package net.minecraftforge.fml.common;\n"
                "public class ModMetadata {\n"
                "    public String getModId() { return \"\"; }\n"
                "    public String getName() { return \"\"; }\n"
                "    public String getVersion() { return \"\"; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/SidedProxy.java": (
                "package net.minecraftforge.fml.common;\n"
                "import java.lang.annotation.*;\n"
                "@Retention(RetentionPolicy.RUNTIME) @Target(ElementType.FIELD)\n"
                "public @interface SidedProxy { String clientSide() default \"\"; String serverSide() default \"\"; }\n"
            ),
            "net/minecraftforge/fml/relauncher/Side.java": (
                "package net.minecraftforge.fml.relauncher;\n"
                "public enum Side { CLIENT, SERVER }\n"
            ),
            "net/minecraftforge/fml/common/FMLCommonHandler.java": (
                "package net.minecraftforge.fml.common;\n"
                "import net.minecraftforge.fml.relauncher.Side;\n"
                "public class FMLCommonHandler {\n"
                "    public static FMLCommonHandler instance() { return null; }\n"
                "    public Side getSide() { return null; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/event/FMLStateEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "import net.minecraftforge.fml.common.ModMetadata;\n"
                "public abstract class FMLStateEvent { public ModMetadata getModMetadata() { return null; } }\n"
            ),
            "net/minecraftforge/fml/common/event/FMLPreInitializationEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "import java.io.File;\n"
                "public class FMLPreInitializationEvent extends FMLStateEvent { public File getSuggestedConfigurationFile() { return null; } }\n"
            ),
            "net/minecraftforge/fml/common/event/FMLInitializationEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "public class FMLInitializationEvent extends FMLStateEvent {}\n"
            ),
            "net/minecraftforge/fml/common/event/FMLPostInitializationEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "public class FMLPostInitializationEvent extends FMLStateEvent {}\n"
            ),
            "net/minecraftforge/fml/common/eventhandler/EventPriority.java": (
                "package net.minecraftforge.fml.common.eventhandler;\n"
                "public enum EventPriority { HIGHEST, HIGH, NORMAL, LOW, LOWEST }\n"
            ),
            "net/minecraftforge/fml/common/eventhandler/Event.java": (
                "package net.minecraftforge.fml.common.eventhandler;\n"
                "public class Event {}\n"
            ),
            "net/minecraftforge/fml/common/eventhandler/EventBus.java": (
                "package net.minecraftforge.fml.common.eventhandler;\n"
                "public class EventBus {\n"
                "    public void register(Object target) {}\n"
                "    public boolean post(Event event) { return false; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/eventhandler/SubscribeEvent.java": (
                "package net.minecraftforge.fml.common.eventhandler;\n"
                "import java.lang.annotation.*;\n"
                "@Retention(RetentionPolicy.RUNTIME) @Target(ElementType.METHOD)\n"
                "public @interface SubscribeEvent {\n"
                "    EventPriority priority() default EventPriority.NORMAL;\n"
                "    boolean receiveCanceled() default false;\n"
                "}\n"
            ),
            "net/minecraftforge/common/MinecraftForge.java": (
                "package net.minecraftforge.common;\n"
                "import net.minecraftforge.fml.common.eventhandler.EventBus;\n"
                "public class MinecraftForge { public static final EventBus EVENT_BUS = new EventBus(); }\n"
            ),
            "net/minecraftforge/fml/common/registry/IForgeRegistryEntry.java": (
                "package net.minecraftforge.fml.common.registry;\n"
                "public interface IForgeRegistryEntry<T> { String getRegistryName(); T setRegistryName(String name); }\n"
            ),
            "net/minecraftforge/fml/common/registry/IForgeRegistry.java": (
                "package net.minecraftforge.fml.common.registry;\n"
                "import java.util.Collection;\n"
                "public interface IForgeRegistry<T> { void register(T value); T getValue(String name); Collection<String> getKeys(); }\n"
            ),
            "net/minecraftforge/fml/common/registry/GameRegistry.java": (
                "package net.minecraftforge.fml.common.registry;\n"
                "public class GameRegistry {\n"
                "    public static <K> IForgeRegistry<K> findRegistry(Class<K> type) { return null; }\n"
                "    public static <K> K register(K value) { return value; }\n"
                "    public static <K> K register(K value, String name) { return value; }\n"
                "    public static <K> K register(K value, String modid, String path) { return value; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/network/NetworkRegistry.java": (
                "package net.minecraftforge.fml.common.network;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;\n"
                "public class NetworkRegistry {\n"
                "    public static final NetworkRegistry INSTANCE = new NetworkRegistry();\n"
                "    public SimpleNetworkWrapper newSimpleChannel(String name) { return null; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/network/simpleimpl/IMessage.java": (
                "package net.minecraftforge.fml.common.network.simpleimpl;\n"
                "public interface IMessage {}\n"
            ),
            "net/minecraftforge/fml/common/network/simpleimpl/IMessageHandler.java": (
                "package net.minecraftforge.fml.common.network.simpleimpl;\n"
                "public interface IMessageHandler<REQ extends IMessage, REPLY extends IMessage> { REPLY onMessage(REQ message, MessageContext context); }\n"
            ),
            "net/minecraftforge/fml/common/network/simpleimpl/MessageContext.java": (
                "package net.minecraftforge.fml.common.network.simpleimpl;\n"
                "public class MessageContext {}\n"
            ),
            "net/minecraftforge/fml/common/network/simpleimpl/SimpleNetworkWrapper.java": (
                "package net.minecraftforge.fml.common.network.simpleimpl;\n"
                "import net.minecraftforge.fml.relauncher.Side;\n"
                "public class SimpleNetworkWrapper {\n"
                "    public <REQ extends IMessage, REPLY extends IMessage> SimpleNetworkWrapper registerMessage(\n"
                "            Class<? extends IMessageHandler<REQ, REPLY>> handlerClass, Class<REQ> messageClass, int discriminator, Side side) { return this; }\n"
                "    public void sendToAll(IMessage message) {}\n"
                "    public void sendToServer(IMessage message) {}\n"
                "}\n"
            ),
        },
        "sources": {
            "demo/forgedemo/IProxy.java": (
                "package demo.forgedemo;\n"
                "public interface IProxy { String sideName(); }\n"
            ),
            "demo/forgedemo/ServerProxy.java": (
                "package demo.forgedemo;\n"
                "public class ServerProxy implements IProxy { public String sideName() { return \"server-proxy\"; } }\n"
            ),
            "demo/forgedemo/ClientProxy.java": (
                "package demo.forgedemo;\n"
                "public class ClientProxy implements IProxy { public String sideName() { return \"client-proxy\"; } }\n"
            ),
            "demo/forgedemo/BusWatcher.java": (
                "package demo.forgedemo;\n"
                "import net.minecraftforge.fml.common.Mod;\n"
                "import net.minecraftforge.fml.common.eventhandler.EventPriority;\n"
                "import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;\n"
                "@Mod.EventBusSubscriber(modid = \"forgedemo\")\n"
                "public class BusWatcher {\n"
                "    public static String seen = \"(none)\";\n"
                "    @SubscribeEvent(priority = EventPriority.HIGH)\n"
                "    public static void onPing(LegacyForgeDemo.PingEvent event) { seen = \"sub:\" + event.getMessage(); }\n"
                "}\n"
            ),
            "demo/forgedemo/LegacyForgeDemo.java": (
                "package demo.forgedemo;\n"
                "import net.minecraftforge.common.MinecraftForge;\n"
                "import net.minecraftforge.fml.common.FMLCommonHandler;\n"
                "import net.minecraftforge.fml.common.Mod;\n"
                "import net.minecraftforge.fml.common.ModMetadata;\n"
                "import net.minecraftforge.fml.common.SidedProxy;\n"
                "import net.minecraftforge.fml.common.event.FMLInitializationEvent;\n"
                "import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;\n"
                "import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;\n"
                "import net.minecraftforge.fml.common.eventhandler.Event;\n"
                "import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;\n"
                "import net.minecraftforge.fml.common.network.NetworkRegistry;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.IMessage;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;\n"
                "import net.minecraftforge.fml.common.registry.GameRegistry;\n"
                "import net.minecraftforge.fml.common.registry.IForgeRegistryEntry;\n"
                "@Mod(modid = \"forgedemo\", name = \"Legacy Forge Demo\", version = \"1.2\", mcversion = \"1.12.2\")\n"
                "public class LegacyForgeDemo {\n"
                "    private static final StringBuilder LOG = new StringBuilder();\n"
                "    private static String modId = \"?\";\n"
                "    private static String configName = \"?\";\n"
                "    private static String busMessage = \"(none)\";\n"
                "    private static String proxyName = \"(none)\";\n"
                "    private static String sideName = \"(none)\";\n"
                "    private static String registryName = \"(none)\";\n"
                "    private static int channelMessages = -1;\n"
                "    public static class TestEntry implements IForgeRegistryEntry<TestEntry> {\n"
                "        private String name;\n"
                "        public String getRegistryName() { return name; }\n"
                "        public TestEntry setRegistryName(String name) { this.name = name; return this; }\n"
                "    }\n"
                "    public static class PingMsg implements IMessage {\n"
                "        public static int handled = 0;\n"
                "    }\n"
                "    public static class PingHandler implements IMessageHandler<PingMsg, PingMsg> {\n"
                "        public PingMsg onMessage(PingMsg message, MessageContext context) { PingMsg.handled++; return null; }\n"
                "    }\n"
                "    @SidedProxy(clientSide = \"demo.forgedemo.ClientProxy\", serverSide = \"demo.forgedemo.ServerProxy\")\n"
                "    public static IProxy proxy;\n"
                "    public static class PingEvent extends Event {\n"
                "        private final String message;\n"
                "        public PingEvent(String message) { this.message = message; }\n"
                "        public String getMessage() { return message; }\n"
                "    }\n"
                "    @Mod.EventHandler\n"
                "    public void preInit(FMLPreInitializationEvent event) {\n"
                "        ModMetadata meta = event.getModMetadata();\n"
                "        modId = meta.getModId();\n"
                "        configName = event.getSuggestedConfigurationFile().getName();\n"
                "        proxyName = proxy.sideName();\n"
                "        sideName = FMLCommonHandler.instance().getSide().name();\n"
                "        LOG.append(\"preInit(\").append(meta.getName()).append(\")\");\n"
                "        MinecraftForge.EVENT_BUS.register(this);\n"
                "        registryName = GameRegistry.register(new TestEntry(), \"forgedemo\", \"test_entry\").getRegistryName();\n"
                "        SimpleNetworkWrapper network = NetworkRegistry.INSTANCE.newSimpleChannel(\"forgedemo\");\n"
                "        network.registerMessage(PingHandler.class, PingMsg.class, 0, net.minecraftforge.fml.relauncher.Side.SERVER);\n"
                "        network.sendToServer(new PingMsg());\n"
                "        channelMessages = PingMsg.handled;\n"
                "    }\n"
                "    @Mod.EventHandler\n"
                "    public void init(FMLInitializationEvent event) {\n"
                "        LOG.append(\">init\");\n"
                "        MinecraftForge.EVENT_BUS.post(new PingEvent(\"hello-bus\"));\n"
                "    }\n"
                "    @Mod.EventHandler\n"
                "    public void postInit(FMLPostInitializationEvent event) { LOG.append(\">postInit\"); }\n"
                "    @SubscribeEvent\n"
                "    public void onPing(PingEvent event) { busMessage = event.getMessage(); }\n"
                "    public static String report() {\n"
                "        return \"modid=\" + modId + \" lifecycle=\" + LOG + \" config=\" + configName + \" bus=\" + busMessage\n"
                "                + \" proxy=\" + proxyName + \" side=\" + sideName + \" watcher=\" + BusWatcher.seen\n"
                "                + \" registry=\" + registryName + \" netMsgs=\" + channelMessages;\n"
                "    }\n"
                "}\n"
            )
        },
        "probe": "demo.forgedemo.LegacyForgeDemo#report",
    },
]


def build_demo_mod(demo: dict, work: Path, out_dir: Path) -> None:
    """Compiles a tiny 'legacy Forge mod' jar: probes compiled against old-version stub classes, mcmod.info, probe list."""
    import json

    if work.exists():
        shutil.rmtree(work)
    src = work / "src"
    classes = work / "classes"
    classes.mkdir(parents=True)
    java_files = []
    for rel, text in {**demo["stubs"], **demo["sources"]}.items():
        path = src / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        java_files.append(str(path))
    subprocess.run([java_tool("javac"), "--release", "21", "-d", str(classes), *java_files], check=True)

    out_dir.mkdir(parents=True, exist_ok=True)
    jar_path = out_dir / demo["jar"]
    info = [{"modid": demo["modid"], "name": demo["name"], "version": "1.0", "mcversion": demo["mcversion"]}]
    with zipfile.ZipFile(jar_path, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("mcmod.info", json.dumps(info))
        z.writestr("META-INF/legacyconnector/probe.txt", demo["probe"] + "\n")
        stub_classes = {rel[:-len(".java")] for rel in demo["stubs"]}
        for path in sorted(p for p in classes.rglob("*.class") if p.is_file()):
            rel = path.relative_to(classes).as_posix()
            if any(rel == stub + ".class" or rel.startswith(stub + "$") for stub in stub_classes):
                continue  # the stub was only there so javac had a type to compile against
            z.write(path, rel)
    print("demo legacy mod:", jar_path.relative_to(out_dir.parents[1]), f"({jar_path.stat().st_size} bytes)")


if __name__ == "__main__":
    raise SystemExit(main())