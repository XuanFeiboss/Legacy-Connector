#!/usr/bin/env python3
"""Builds the Fabric host jar(s) of the Legacy Connector translation layer.

One source tree builds one jar per Minecraft host version (Fabric host = the Minecraft version Fabric
runs the game on):
    fabric/src/main/java                          shared mod + Forge 1.12.2 shim sources (host independent)
    fabric/compile-stubs/java                     compile-only stubs named with host intermediary names
                                                  (net/minecraft/class_2960 = ResourceLocation); never packaged
    fabric/hosts/<mc>/fabric.mod.json             per-host metadata (MC dependency, version)
    fabric/build/legacyconnector-fabric-<mc>-<ver>.jar   output, one per host

Hosts built by default: 1.21.1 and 1.21.11 (pass --mc to choose).

What it does, for each host <mc>
  1. Downloads (once, cached under build/fabric-<mc>/cache):
       - fabric-loader 0.20.1 (compile-time API of PreLaunchEntrypoint),
       - the host's Yarn mergedv2 mappings (official -> intermediary -> named),
       - log4j-api 2.17.1 (compile-time only, for the FMLLog shim; Minecraft ships it at run time).
     and, once (cached under build/fabric-1.21.1/cache):
       - Mojang's 1.21.1 client mappings (official -> Mojang) and Yarn's 1.21.1 mergedv2.
  2. Builds the canonical table (1.21.1 Mojang -> intermediary), then filters it to the host:
       - class rows are kept when the intermediary class still exists in <mc>,
       - member rows (MojangOwner|MojangName|MojangDescriptor -> intermediary name) are kept when the
         host still has the same intermediary member (same intermediary owner, member name and
         intermediary descriptor).
     Intermediary names are the stable identity across Minecraft versions, so the canonical name space
     (1.21.1 Mojang) stays fixed and only the host-side rows that still resolve change.
     Output (build/fabric-<mc>/generated-resources/legacyconnector/fabric/):
       host-intermediary.tsv, host-intermediary-members.tsv, host.txt
  3. Compiles the host-independent rule package (loader/.../loader/rule + LegacyVersion), the Fabric mod
     sources (fabric/src/main/java) against fabric-loader.
  4. Assembles the jar: classes + fabric.mod.json (hosts/<mc>/) + the rule tables ClassRuleSources reads
     + the member table + the host name tables.
  5. Runs org.kylebeep.legacyconnector.fabric.FabricSelfCheck from the jar.
  6. Builds the demo legacy mod jars (the same for every host) into build/fabric-<mc>/demo-mods for the
     real Fabric server smoke test.

Usage: python3 tools/fabric/build_fabric.py [--mc 1.21.11] [--mc 1.21.1] [--no-demos]
Java 21 is taken from $JAVA_HOME/bin (fallback: javac/java on PATH).
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.request
import zipfile
from pathlib import Path

CANONICAL_MC = "1.21.1"  # the canonical Mojang name space the single class rule is written in
DEFAULT_HOSTS = ["1.21.1", "1.21.11"]
FABRIC_LOADER_VERSION = "0.20.1"
MOD_VERSION = "0.1.0"
MOD_ID = "legacyconnector-fabric"
# Compile-time only: FMLLog (net.minecraftforge.fml.common) logs through log4j2, which Minecraft itself
# ships at run time; the jar is never packaged into the mod.
LOG4J_API_VERSION = "2.17.1"
LOG4J_API_URL = (
    f"https://repo1.maven.org/maven2/org/apache/logging/log4j/log4j-api/{LOG4J_API_VERSION}/log4j-api-{LOG4J_API_VERSION}.jar"
)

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
    "forward/1.12.2/mc-classes-extra.tsv",
    "forward/1.13.2/mc-classes.tsv",
    "forward/1.14.4/mc-classes.tsv",
    "forward/1.15.2/mc-classes.tsv",
    "forward/1.16.5/mc-classes.tsv",
    "forward/1.17.1/mc-classes.tsv",
    "forward/1.18.2/mc-classes.tsv",
    "forward/1.19.2/mc-classes.tsv",
    "forward/1.20.1/mc-classes.tsv",
]

# Member-level tables (read by FabricHostMembers, not ClassRuleSources).
MEMBER_TABLES = [
    "forward/1.12.2/srg-canonical.tsv",
    "forward/1.12.2/srg-canonical-extra.tsv",
    "forward/1.12.2/field-getters.tsv",
    "fabric/host-supers.tsv",
    "fabric/final-host-methods.txt",
]

# Resources generated per host into generated-resources/legacyconnector/fabric/.
HOST_RESOURCE_FILES = ["host-intermediary.tsv", "host-intermediary-members.tsv", "host.txt", "client-only-intermediary.txt"]

# Canonical host classes redirected to a shipped compatibility shim because the legacy 1.12.2 shape
# (super constructors / static surface) cannot be answered by the host class.
SHIM_CLASS_OVERRIDES = {
    "net/minecraft/world/level/saveddata/SavedData": "org/kylebeep/legacyconnector/fabric/shims/WorldSavedDataShim",
    "net/minecraft/world/level/levelgen/feature/Feature": "org/kylebeep/legacyconnector/fabric/shims/WorldGeneratorShim",
}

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


def ensure_log4j(repo: Path) -> Path:
    """Compile-time log4j-api for the FMLLog shim (cached under build/fabric-1.21.1/cache)."""
    cache = repo / "build" / f"fabric-{CANONICAL_MC}" / "cache"
    jar = cache / f"log4j-api-{LOG4J_API_VERSION}.jar"
    fetch(LOG4J_API_URL, jar)
    return jar


def resolve_client_mappings_url(mc: str) -> str:
    with urllib.request.urlopen(VERSION_MANIFEST_URL, timeout=60) as resp:
        manifest = json.load(resp)
    entry = next((v for v in manifest["versions"] if v["id"] == mc), None)
    if entry is None:
        sys.exit(f"error: Minecraft version {mc} is not in {VERSION_MANIFEST_URL}")
    with urllib.request.urlopen(entry["url"], timeout=60) as resp:
        version = json.load(resp)
    return version["downloads"]["client_mappings"]["url"]


def resolve_yarn_version(mc: str) -> str:
    with urllib.request.urlopen(YARN_METADATA_URL, timeout=60) as resp:
        text = resp.read().decode("utf-8")
    builds = [
        (int(m.group(1)), m.group(0))
        for m in re.finditer(re.escape(mc) + r"\+build\.(\d+)(?![\w.+-])", text)
    ]
    if not builds:
        sys.exit(f"error: no Yarn build for {mc} in {YARN_METADATA_URL}")
    return max(builds)[1]


def ensure_inputs(repo: Path, mc: str, need_client_mappings: bool) -> tuple[Path, Path | None, Path]:
    """Downloads (once) what building host <mc> needs; returns (cache dir, client.txt or None, yarn jar)."""
    cache = repo / "build" / f"fabric-{mc}" / "cache"
    cache.mkdir(parents=True, exist_ok=True)
    loader_jar = cache / f"fabric-loader-{FABRIC_LOADER_VERSION}.jar"
    fetch(LOADER_URL, loader_jar)
    client_txt: Path | None = None
    if need_client_mappings:
        client_txt = cache / f"client-mappings-{mc}.txt"
        if not client_txt.exists():
            fetch(resolve_client_mappings_url(mc), client_txt, timeout=180)
    yarn_version = resolve_yarn_version(mc)
    yarn_jar = cache / f"yarn-mergedv2-{yarn_version}.jar"
    if not yarn_jar.exists():
        fetch(f"https://maven.fabricmc.net/net/fabricmc/yarn/{yarn_version}/yarn-{yarn_version}-mergedv2.jar", yarn_jar)
    return cache, client_txt, yarn_jar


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


def rewrite_desc(desc: str, classes: dict[str, str]) -> str:
    """Rewrites every L<name>; in a JVM descriptor through classes (unknown names are kept)."""
    out = []
    i, n = 0, len(desc)
    while i < n:
        if desc[i] == "L":
            j = desc.find(";", i)
            if j < 0:
                out.append(desc[i:])
                break
            name = desc[i + 1 : j]
            out.append("L" + classes.get(name, name) + ";")
            i = j + 1
        else:
            out.append(desc[i])
            i += 1
    return "".join(out)


def build_canonical_tables(client_txt: Path, tiny: str) -> tuple[dict[str, str], dict[str, str], dict, dict]:
    """(canonical 1.21.1 Mojang -> intermediary classes, canonical member table, coverage, yarn version info)."""
    obf_to_mojang = parse_client_mappings(client_txt)
    pairs: dict[str, str] = {}
    missing = 0
    for official, intermediary in parse_yarn_classes(tiny):
        mojang = obf_to_mojang.get(official)
        if mojang is None:
            missing += 1
            continue
        previous = pairs.get(mojang)
        if previous is not None and previous != intermediary:
            sys.exit(f"error: conflicting intermediary names for {mojang}: {previous} vs {intermediary}")
        pairs[mojang] = intermediary
    if pairs.get("net/minecraft/world/level/block/Block") != "net/minecraft/class_2248":
        sys.exit("error: canonical table fails the Block -> class_2248 sanity check")

    compat = Path(__file__).resolve().parents[1] / "compat"
    sys.path.insert(0, str(compat))
    from mojang_intermediary import generate as generate_member_table

    members, member_coverage = generate_member_table(client_txt, tiny)
    return pairs, members, member_coverage, {"yarnClassesWithoutMojangName": missing}


def host_universe(tiny: str) -> tuple[set[str], set[str], dict[str, str]]:
    """The intermediary name universe of a host Yarn mergedv2 tiny.

    Returns (intermediary class names, 'interOwner|interName|interDescriptor' member rows, obf -> intermediary classes).
    Member descriptors in a mergedv2 tiny are written in the official namespace, so each one is rewritten
    into the intermediary namespace before comparison.
    """
    obf_to_inter: dict[str, str] = {}
    raw_members: list[tuple[str, str, str]] = []
    current: str | None = None
    for line in tiny.split("\n"):
        if not line:
            continue
        if line.startswith("c\t"):
            parts = line.split("\t")
            if len(parts) >= 3:
                obf_to_inter[parts[1]] = parts[2]
                current = parts[1]
            continue
        if line[0] == "\t" and current is not None:
            # member lines carry a leading tab: ['', 'm'/'f', obfDesc, obfName, intermediaryName, namedName]
            parts = line.split("\t")
            if len(parts) >= 6:
                raw_members.append((current, parts[4], parts[2]))
    host_classes = set(obf_to_inter.values())
    host_members = set()
    for owner, name, obf_desc in raw_members:
        host_members.add(f"{obf_to_inter[owner]}|{name}|{rewrite_desc(obf_desc, obf_to_inter)}")
    return host_classes, host_members, obf_to_inter


_INTERMEDIARY_ID = re.compile(r"(method|field)_\d+")


def _intermediary_id(name: str) -> bool:
    """True when the name is an intermediary id (method_1234 / field_1234) rather than a kept name."""
    return _INTERMEDIARY_ID.fullmatch(name) is not None


def filter_to_host(
    canon_classes: dict[str, str],
    canon_members: dict[str, str],
    host_classes: set[str],
    host_members: set[str],
) -> tuple[dict[str, str], dict[str, str], dict[str, int]]:
    """Keeps only the canonical rows whose intermediary name still resolves in the host version."""
    classes = {mojang: inter for mojang, inter in canon_classes.items() if inter in host_classes}
    members: dict[str, str] = {}
    dead_owner = dead_member = 0
    for key, inter in canon_members.items():
        owner, _, desc = key.split("|", 2)
        inter_owner = canon_classes.get(owner)
        if inter_owner is None or inter_owner not in host_classes:
            dead_owner += 1
            continue
        inter_desc = rewrite_desc(desc, canon_classes)
        if f"{inter_owner}|{inter}|{inter_desc}" in host_members or not _intermediary_id(inter):
            # Kept member names (no method_/field_ id: getString, LOGGER, GL_* constants...) are not listed
            # by the Yarn tiny, so the host universe cannot confirm them; the owner existing in the host is
            # the check (their name is identical on every host that still has the member).
            members[key] = inter
        else:
            dead_member += 1
    stats = {
        "classes": len(classes),
        "classesDropped": len(canon_classes) - len(classes),
        "members": len(members),
        "membersDroppedOwnerGone": dead_owner,
        "membersDroppedMemberGone": dead_member,
    }
    return classes, members, stats


def write_host_resources(
    res_dir: Path,
    host_mc: str,
    host_yarn: str,
    canon_yarn: str,
    classes: dict[str, str],
    members: dict[str, str],
) -> None:
    fabric_dir = res_dir / "legacyconnector" / "fabric"
    fabric_dir.mkdir(parents=True, exist_ok=True)
    with open(fabric_dir / "host-intermediary.tsv", "w", encoding="utf-8", newline="\n") as f:
        f.write(
            f"# canonical {CANONICAL_MC} Mojang class name\tFabric intermediary class name in the {host_mc} host"
            " (generated at build time, do not edit)\n"
            f"# canonical rows joined from Mojang client mappings {CANONICAL_MC} and Yarn {canon_yarn}; "
            f"kept only while the intermediary class exists in Yarn {host_yarn}\n"
        )
        for mojang in sorted(classes):
            target = SHIM_CLASS_OVERRIDES.get(mojang, classes[mojang])
            f.write(f"{mojang}\t{target}\n")
    with open(fabric_dir / "host-intermediary-members.tsv", "w", encoding="utf-8", newline="\n") as f:
        f.write(
            f"# canonical {CANONICAL_MC} Mojang owner|name|descriptor\tFabric intermediary member name in the {host_mc} host"
            " (generated at build time, do not edit)\n"
            f"# kept only while the host still has the same intermediary member (owner, name, intermediary descriptor); "
            f"host universe from Yarn {host_yarn}\n"
        )
        for key in sorted(members):
            f.write(f"{key}\t{members[key]}\n")
    (fabric_dir / "host.txt").write_text(f"{host_mc}\n", encoding="utf-8")
    # Intermediary names of client-only classes (absent on a dedicated server), used by
    # FabricForgeLifecycle to recognise "this mod needs the client" linkage errors.
    with open(fabric_dir / "client-only-intermediary.txt", "w", encoding="utf-8", newline="\n") as f:
        for mojang in sorted(classes):
            if mojang.startswith(("net/minecraft/client/", "com/mojang/blaze3d/", "com/mojang/realmsclient/")):
                f.write(classes[mojang].replace("/", ".") + "\n")


def build_host(repo: Path, host_mc: str, canon: tuple[dict[str, str], dict[str, str], str], build_demos: bool) -> Path:
    canon_classes, canon_members, canon_yarn = canon
    build = repo / "build" / f"fabric-{host_mc}"
    cache = build / "cache"
    generated = build / "generated-resources"
    classes_dir = build / "classes"

    # 1. host inputs (loader jar + host Yarn mergedv2)
    cache, _, yarn_jar = ensure_inputs(repo, host_mc, need_client_mappings=False)
    loader_jar = cache / f"fabric-loader-{FABRIC_LOADER_VERSION}.jar"
    host_yarn = yarn_jar.name.removeprefix("yarn-mergedv2-").removesuffix(".jar")
    with zipfile.ZipFile(yarn_jar) as z:
        host_tiny = z.read("mappings/mappings.tiny").decode("utf-8")

    # 2. host tables: canonical 1.21.1 table filtered to what the host still resolves
    if generated.exists():
        shutil.rmtree(generated)
    generated.mkdir(parents=True)
    host_classes, host_members, _ = host_universe(host_tiny)
    if "net/minecraft/class_2248" not in host_classes:
        sys.exit(f"error: host {host_mc} Yarn has no class_2248 (Block); wrong mappings?")
    h_classes, h_members, stats = filter_to_host(canon_classes, canon_members, host_classes, host_members)
    write_host_resources(generated, host_mc, host_yarn, canon_yarn, h_classes, h_members)
    print(
        f"[{host_mc}] host tables: classes {stats['classes']}/{len(canon_classes)} "
        f"({stats['classesDropped']} not in host), members {stats['members']}/{len(canon_members)} "
        f"({stats['membersDroppedOwnerGone']} owner gone, {stats['membersDroppedMemberGone']} member gone/shaped); "
        f"host Yarn {host_yarn}"
    )

    # 3. compile (shared rule package + shared Fabric mod sources)
    rule_dir = repo / "loader" / "src" / "main" / "java" / "org" / "kylebeep" / "legacyconnector" / "loader" / "rule"
    legacy_version = rule_dir.parent / "LegacyVersion.java"
    fabric_src = repo / "fabric" / "src" / "main" / "java"
    stub_src = repo / "fabric" / "compile-stubs" / "java"
    sources = (
        sorted(rule_dir.glob("*.java"))
        + [legacy_version]
        + sorted(fabric_src.rglob("*.java"))
        + sorted(stub_src.rglob("*.java"))
    )
    if classes_dir.exists():
        shutil.rmtree(classes_dir)
    classes_dir.mkdir(parents=True)
    log4j_jar = ensure_log4j(repo)
    cmd = [
        java_tool("javac"),
        "--release",
        "21",
        "-encoding",
        "UTF-8",
        "-cp",
        os.pathsep.join([str(loader_jar), str(log4j_jar)]),
        "-d",
        str(classes_dir),
        *map(str, sources),
    ]
    print(f"[{host_mc}] javac: {len(sources)} sources")
    subprocess.run(cmd, check=True)

    # 4. resources + jar
    res = generated
    host_mod_json = repo / "fabric" / "hosts" / host_mc / "fabric.mod.json"
    if not host_mod_json.exists():
        sys.exit(f"error: missing {host_mod_json} for host {host_mc}")
    shutil.copyfile(host_mod_json, res / "fabric.mod.json")
    rule_res = repo / "loader" / "src" / "main" / "resources" / "legacyconnector"
    for rel in RULE_TABLES + MEMBER_TABLES:
        src = rule_res / rel
        dst = res / "legacyconnector" / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
    for name in HOST_RESOURCE_FILES:
        if not (res / "legacyconnector" / "fabric" / name).exists():
            sys.exit(f"error: host resource {name} was not generated for {host_mc}")

    out_jar = repo / "fabric" / "build" / f"{MOD_ID}-{host_mc}-{MOD_VERSION}.jar"
    out_jar.parent.mkdir(parents=True, exist_ok=True)
    if out_jar.exists():
        out_jar.unlink()
    with zipfile.ZipFile(out_jar, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr(
            "META-INF/MANIFEST.MF",
            f"Manifest-Version: 1.0\r\nCreated-By: legacyconnector fabric-{host_mc} build\r\n\r\n",
        )
        # Compile-only stubs (net/minecraft/class_*) are supplied by the Fabric host. A small whitelist of
        # legacy-only shim classes (classes the host no longer has, created by the translation layer's
        # canonical fallback) is packaged from fabric/src/main/java instead.
        shim_whitelist = (
            "net/minecraft/entity/EntityList",
            "net/minecraft/world/level/material/Material",
            "net/minecraft/command/ICommand",
            "net/minecraft/command/ICommandSender",
            "net/minecraft/command/CommandBase",
            "net/minecraft/entity/IEntityMultiPart",
            "net/minecraft/world/item/ItemPropertyFunction",
            "net/minecraft/launchwrapper/Launch",
            "net/minecraft/world/gen/IChunkGenerator",
            "net/minecraft/world/InteractionResultHolder",
        )
        for root in (classes_dir, res):
            for path in sorted(p for p in root.rglob("*") if p.is_file()):
                rel = path.relative_to(root).as_posix()
                if root == classes_dir and rel.startswith("net/minecraft/") and not any(
                    rel == shim + ".class" or rel.startswith(shim + "$") or rel.startswith(shim + "/") for shim in shim_whitelist
                ):
                    continue  # compile-only stub: the Fabric host provides the real net.minecraft.class_* class
                z.write(path, rel)
    print(f"[{host_mc}] jar: {out_jar.relative_to(repo)} ({out_jar.stat().st_size / 1024:.0f} KiB)")

    # 5. self-check from the jar classpath
    subprocess.run(
        [java_tool("java"), "-cp", str(out_jar), "org.kylebeep.legacyconnector.fabric.FabricSelfCheck"],
        check=True,
    )

    # 6. demo legacy mod jars for the real Fabric server smoke test (identical for every host)
    if build_demos:
        demo_out = build / "demo-mods"
        if demo_out.exists():
            shutil.rmtree(demo_out)
        for demo in DEMOS:
            build_demo_mod(demo, build / "demo-src" / demo["modid"], demo_out, repo)
    return out_jar


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[2])
    ap.add_argument(
        "--mc",
        action="append",
        dest="hosts",
        help=f"Minecraft host version to build (repeatable; default: {' '.join(DEFAULT_HOSTS)})",
    )
    ap.add_argument("--no-demos", action="store_true", help="skip building the demo legacy mod jars")
    args = ap.parse_args()
    repo: Path = args.repo
    hosts: list[str] = args.hosts or DEFAULT_HOSTS

    # canonical 1.21.1 inputs (Mojang client mappings + Yarn) -> canonical class/member tables
    canon_cache, canon_client, canon_yarn_jar = ensure_inputs(repo, CANONICAL_MC, need_client_mappings=True)
    canon_yarn = canon_yarn_jar.name.removeprefix("yarn-mergedv2-").removesuffix(".jar")
    with zipfile.ZipFile(canon_yarn_jar) as z:
        canon_tiny = z.read("mappings/mappings.tiny").decode("utf-8")
    canon_classes, canon_members, member_cov, class_cov = build_canonical_tables(canon_client, canon_tiny)
    print(
        f"canonical {CANONICAL_MC}: classes {len(canon_classes)} (yarn classes without a Mojang name: "
        f"{class_cov['yarnClassesWithoutMojangName']}), members {len(canon_members)} "
        f"(methods {member_cov['matchedMethods']}/{member_cov['mojangMethodRows']}, "
        f"fields {member_cov['matchedFields']}/{member_cov['mojangFieldRows']}); "
        f"Yarn {canon_yarn}, Mojang client mappings {canon_client.name}"
    )

    for host_mc in hosts:
        build_host(repo, host_mc, (canon_classes, canon_members, canon_yarn), not args.no_demos)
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
                "    public static int func_154354_b(int number, int interval) { return 0; }\n"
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
                "    // roundUp was renamed to roundToward after 1.14.4: only the SRG -> canonical 1.21.1 chain finds it\n"
                "    public static String roundUpOf() {\n"
                "        return \"roundUp(5,4)=\" + MathHelper.func_154354_b(5, 4);\n"
                "    }\n"
                "}\n"
            )
        },
        "probe": "demo.member.MemberProbe#floorOf\ndemo.member.MemberProbe#roundUpOf",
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
                "    @Retention(RetentionPolicy.RUNTIME) @Target(ElementType.FIELD) @interface Instance {}\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/Loader.java": (
                "package net.minecraftforge.fml.common;\n"
                "import java.util.List;\n"
                "import java.util.Map;\n"
                "public class Loader {\n"
                "    public static Loader instance() { return null; }\n"
                "    public static boolean isModLoaded(String modid) { return false; }\n"
                "    public static boolean isDedicatedServer() { return false; }\n"
                "    public Map<String, ModContainer> getIndexedModList() { return null; }\n"
                "    public List<ModContainer> getActiveModList() { return null; }\n"
                "    public ModContainer getModContainer(String modid) { return null; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/ModContainer.java": (
                "package net.minecraftforge.fml.common;\n"
                "public interface ModContainer { String getModId(); String getName(); String getVersion(); Object getMod(); ModMetadata getMetadata(); }\n"
            ),
            "net/minecraftforge/fml/common/FMLLog.java": (
                "package net.minecraftforge.fml.common;\n"
                "public class FMLLog { public static void info(String format, Object... data) {} }\n"
            ),
            "net/minecraftforge/common/ForgeVersion.java": (
                "package net.minecraftforge.common;\n"
                "public class ForgeVersion { public static final String mcVersion = \"1.12.2\"; public static final String majorVersion = \"14\"; public static final String minorVersion = \"23\"; }\n"
            ),
            "net/minecraftforge/common/ForgeModContainer.java": (
                "package net.minecraftforge.common;\n"
                "public class ForgeModContainer { public static boolean forgeCloudsEnabled = true; }\n"
            ),
            "net/minecraftforge/common/util/Constants.java": (
                "package net.minecraftforge.common.util;\n"
                "public class Constants { public static class NBT { public static final byte TAG_COMPOUND = 10; } }\n"
            ),
            "net/minecraftforge/event/RegistryEvent.java": (
                "package net.minecraftforge.event;\n"
                "import net.minecraftforge.fml.common.eventhandler.Event;\n"
                "import net.minecraftforge.registries.IForgeRegistry;\n"
                "import net.minecraftforge.registries.IForgeRegistryEntry;\n"
                "public class RegistryEvent<T extends IForgeRegistryEntry<T>> extends Event {\n"
                "    public static class Register<T extends IForgeRegistryEntry<T>> extends RegistryEvent<T> {\n"
                "        private final IForgeRegistry<T> registry;\n"
                "        public Register(IForgeRegistry<T> registry) { this.registry = registry; }\n"
                "        public IForgeRegistry<T> getRegistry() { return registry; }\n"
                "    }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/gameevent/TickEvent.java": (
                "package net.minecraftforge.fml.common.gameevent;\n"
                "import net.minecraftforge.fml.common.eventhandler.Event;\n"
                "public class TickEvent extends Event {\n"
                "    public static class ServerTickEvent extends TickEvent {}\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/event/FMLLoadCompleteEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "public class FMLLoadCompleteEvent extends FMLStateEvent {}\n"
            ),
            "net/minecraftforge/fml/common/event/FMLServerStartingEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "public class FMLServerStartingEvent extends FMLStateEvent {}\n"
            ),
            "net/minecraftforge/fml/common/event/FMLServerStoppingEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "public class FMLServerStoppingEvent extends FMLStateEvent {}\n"
            ),
            "net/minecraftforge/common/config/Configuration.java": (
                "package net.minecraftforge.common.config;\n"
                "import java.io.File;\n"
                "public class Configuration {\n"
                "    public Configuration(File file) {}\n"
                "    public void load() {}\n"
                "    public void save() {}\n"
                "    public int getInt(String category, String key, int defaultValue, int minValue, int maxValue, String comment) { return defaultValue; }\n"
                "    public int getInt(String category, String key, int defaultValue, String comment) { return defaultValue; }\n"
                "    public boolean getBoolean(String category, String key, boolean defaultValue, String comment) { return defaultValue; }\n"
                "    public String getString(String category, String key, String defaultValue, String comment) { return defaultValue; }\n"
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
                "import net.minecraftforge.fml.relauncher.Side;\n"
                "public abstract class FMLStateEvent { public ModMetadata getModMetadata() { return null; } public Side getSide() { return Side.SERVER; } }\n"
            ),
            "net/minecraftforge/fml/common/event/FMLPreInitializationEvent.java": (
                "package net.minecraftforge.fml.common.event;\n"
                "import java.io.File;\n"
                "public class FMLPreInitializationEvent extends FMLStateEvent { public File getSuggestedConfigurationFile() { return null; } public File getSourceFile() { return null; } }\n"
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
                "public class EventBus implements IEventBus {\n"
                "    public void register(Object target) {}\n"
                "    public void unregister(Object target) {}\n"
                "    public boolean post(Event event) { return false; }\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/eventhandler/IEventBus.java": (
                "package net.minecraftforge.fml.common.eventhandler;\n"
                "public interface IEventBus { void register(Object target); void unregister(Object target); boolean post(Event event); }\n"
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
            "net/minecraft/util/ResourceLocation.java": (
                "package net.minecraft.util;\n"
                "public class ResourceLocation {\n"
                "    private final String ns, path;\n"
                "    public ResourceLocation(String all) { int i = all.indexOf(':'); ns = i < 0 ? \"minecraft\" : all.substring(0, i); path = i < 0 ? all : all.substring(i + 1); }\n"
                "    public ResourceLocation(String ns, String path) { this.ns = ns; this.path = path; }\n"
                "    public String toString() { return ns + \":\" + path; }\n"
                "    public boolean equals(Object o) { return o instanceof ResourceLocation r && r.toString().equals(toString()); }\n"
                "    public int hashCode() { return toString().hashCode(); }\n"
                "}\n"
            ),
            "net/minecraftforge/registries/IForgeRegistryEntry.java": (
                "package net.minecraftforge.registries;\n"
                "import net.minecraft.util.ResourceLocation;\n"
                "public interface IForgeRegistryEntry<T> {\n"
                "    T setRegistryName(ResourceLocation name);\n"
                "    ResourceLocation getRegistryName();\n"
                "    default T setRegistryName(String name) { return setRegistryName(new ResourceLocation(name)); }\n"
                "    default T setRegistryName(String modid, String path) { return setRegistryName(new ResourceLocation(modid, path)); }\n"
                "}\n"
            ),
            "net/minecraftforge/registries/IForgeRegistry.java": (
                "package net.minecraftforge.registries;\n"
                "import java.util.Collection;\n"
                "import net.minecraft.util.ResourceLocation;\n"
                "public interface IForgeRegistry<T> extends Iterable<T> {\n"
                "    void register(T value);\n"
                "    T getValue(String name);\n"
                "    T getValue(ResourceLocation name);\n"
                "    boolean containsKey(ResourceLocation key);\n"
                "    ResourceLocation getKey(T value);\n"
                "    Collection<String> getKeys();\n"
                "}\n"
            ),
            "net/minecraftforge/fml/common/registry/GameRegistry.java": (
                "package net.minecraftforge.fml.common.registry;\n"
                "import net.minecraftforge.registries.IForgeRegistry;\n"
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
                "    public <REQ extends IMessage, REPLY extends IMessage> void registerMessage(\n"
                "            Class<? extends IMessageHandler<REQ, REPLY>> handlerClass, Class<REQ> messageClass, int discriminator, Side side) {}\n"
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
            "demo/forgedemo/RegisterWatcher.java": (
                "package demo.forgedemo;\n"
                "import net.minecraftforge.event.RegistryEvent;\n"
                "import net.minecraftforge.fml.common.Mod;\n"
                "import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;\n"
                "import net.minecraftforge.fml.common.gameevent.TickEvent;\n"
                "@Mod.EventBusSubscriber(modid = \"forgedemo\")\n"
                "public class RegisterWatcher {\n"
                "    public static int seen = 0;\n"
                "    @SubscribeEvent\n"
                "    public static void onRegister(RegistryEvent.Register<LegacyForgeDemo.TestEntry> event) {\n"
                "        seen++;\n"
                "        LegacyForgeDemo.TestEntry extra = new LegacyForgeDemo.TestEntry();\n"
                "        extra.setRegistryName(\"forgedemo\", \"event_entry\");\n"
                "        event.getRegistry().register(extra);\n"
                "    }\n"
                "    @SubscribeEvent\n"
                "    public static void onServerTick(TickEvent.ServerTickEvent event) {\n"
                "        // scanned by the lifecycle, never posted by the translation layer\n"
                "    }\n"
                "}\n"
            ),
            "demo/forgedemo/LegacyForgeDemo.java": (
                "package demo.forgedemo;\n"
                "import net.minecraftforge.common.MinecraftForge;\n"
                "import net.minecraftforge.common.config.Configuration;\n"
                "import net.minecraftforge.fml.common.FMLCommonHandler;\n"
                "import net.minecraftforge.fml.common.Loader;\n"
                "import net.minecraftforge.fml.common.Mod;\n"
                "import net.minecraftforge.fml.common.ModMetadata;\n"
                "import net.minecraftforge.fml.common.SidedProxy;\n"
                "import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;\n"
                "import net.minecraftforge.fml.common.event.FMLInitializationEvent;\n"
                "import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;\n"
                "import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;\n"
                "import net.minecraftforge.fml.common.event.FMLServerStartingEvent;\n"
                "import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;\n"
                "import net.minecraftforge.fml.common.eventhandler.Event;\n"
                "import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;\n"
                "import net.minecraftforge.fml.common.network.NetworkRegistry;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.IMessage;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;\n"
                "import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;\n"
                "import net.minecraft.util.ResourceLocation;\n"
                "import net.minecraftforge.common.ForgeModContainer;\n"
                "import net.minecraftforge.common.ForgeVersion;\n"
                "import net.minecraftforge.common.util.Constants;\n"
                "import net.minecraftforge.event.RegistryEvent;\n"
                "import net.minecraftforge.fml.common.FMLLog;\n"
                "import net.minecraftforge.fml.common.ModContainer;\n"
                "import net.minecraftforge.fml.common.eventhandler.IEventBus;\n"
                "import net.minecraftforge.fml.common.registry.GameRegistry;\n"
                "import net.minecraftforge.registries.IForgeRegistry;\n"
                "import net.minecraftforge.registries.IForgeRegistryEntry;\n"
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
                "    private static String cfgSummary = \"?\";\n"
                "    private static String loaderSummary = \"?\";\n"
                "    private static String shimSummary = \"?\";\n"
                "    private static String eventSummary = \"?\";\n"
                "    @Mod.Instance\n"
                "    public static LegacyForgeDemo instance;\n"
                "    @Mod.Instance\n"
                "    public static String instanceModId;\n"
                "    public static class TestEntry implements IForgeRegistryEntry<TestEntry> {\n"
                "        private ResourceLocation name;\n"
                "        public ResourceLocation getRegistryName() { return name; }\n"
                "        public TestEntry setRegistryName(ResourceLocation name) { this.name = name; return this; }\n"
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
                "        Configuration cfg = new Configuration(event.getSuggestedConfigurationFile());\n"
                "        cfg.load();\n"
                "        int answer = cfg.getInt(\"demo\", \"answer\", 42, 0, 100, \"answer value\");\n"
                "        boolean enabled = cfg.getBoolean(\"demo\", \"enabled\", true, \"enabled flag\");\n"
                "        cfg.save();\n"
                "        cfgSummary = \"answer=\" + answer + \",enabled=\" + enabled;\n"
                "        loaderSummary = Loader.isModLoaded(\"forgedemo\") + \"/\" + Loader.isModLoaded(\"absentmod\") + \"/\" + Loader.isDedicatedServer();\n"
                "        FMLLog.info(\"forgedemo preInit: side=%s\", sideName);\n"
                "        IEventBus bus = MinecraftForge.EVENT_BUS;\n"
                "        ModContainer self = Loader.instance().getModContainer(\"forgedemo\");\n"
                "        ModContainer mc = Loader.instance().getModContainer(\"minecraft\");\n"
                "        shimSummary = \"forge=\" + ForgeVersion.majorVersion + \".\" + ForgeVersion.minorVersion\n"
                "                + \",nbt=\" + Constants.NBT.TAG_COMPOUND\n"
                "                + \",clouds=\" + ForgeModContainer.forgeCloudsEnabled\n"
                "                + \",self=\" + (self == null ? \"null\" : self.getModId() + \"@\" + self.getVersion())\n"
                "                + \",mc=\" + (mc == null || mc.getVersion().isEmpty() ? \"bad\" : \"ok\")\n"
                "                + \",bus=\" + (bus != null)\n"
                "                + \",evside=\" + event.getSide().name()\n"
                "                + \",src=\" + (event.getSourceFile() == null ? \"null\" : event.getSourceFile().getName());\n"
                "        LOG.append(\"preInit(\").append(meta.getName()).append(\")\");\n"
                "        MinecraftForge.EVENT_BUS.register(this);\n"
                "        registryName = GameRegistry.register(new TestEntry(), \"forgedemo\", \"test_entry\").getRegistryName().toString();\n"
                "        SimpleNetworkWrapper network = NetworkRegistry.INSTANCE.newSimpleChannel(\"forgedemo\");\n"
                "        network.registerMessage(PingHandler.class, PingMsg.class, 0, net.minecraftforge.fml.relauncher.Side.SERVER);\n"
                "        network.sendToServer(new PingMsg());\n"
                "        channelMessages = PingMsg.handled;\n"
                "    }\n"
                "    @Mod.EventHandler\n"
                "    public void init(FMLInitializationEvent event) {\n"
                "        LOG.append(\">init\");\n"
                "        MinecraftForge.EVENT_BUS.post(new PingEvent(\"hello-bus\"));\n"
                "        IForgeRegistry<TestEntry> registry = GameRegistry.findRegistry(TestEntry.class);\n"
                "        MinecraftForge.EVENT_BUS.post(new RegistryEvent.Register<TestEntry>(registry));\n"
                "        int iterated = 0;\n"
                "        for (TestEntry entry : registry) iterated++;\n"
                "        boolean valueOk = registry.getValue(new ResourceLocation(\"forgedemo\", \"test_entry\")) != null\n"
                "                && registry.containsKey(new ResourceLocation(\"forgedemo\", \"event_entry\"))\n"
                "                && registry.containsKey(new ResourceLocation(\"forgedemo:test_entry\"))\n"
                "                && registry.getValue(new ResourceLocation(\"forgedemo\", \"missing\")) == null\n"
                "                && new ResourceLocation(\"forgedemo\", \"test_entry\").equals(registry.getKey(registry.getValue(\"forgedemo:test_entry\")));\n"
                "        boolean branchOk = registry.containsKey(new ResourceLocation(valueOk ? \"forgedemo\" : \"missing\", valueOk ? \"test_entry\" : \"nope\"))\n"
                "                && registry.getValue(new ResourceLocation(valueOk ? \"forgedemo\" : \"missing_ns\", \"event_entry\")) != null;\n"
                "        eventSummary = \"seen=\" + RegisterWatcher.seen + \",keys=\" + registry.getKeys().size() + \",iter=\" + iterated\n"
                "                + \",value=\" + (valueOk ? \"ok\" : \"bad\") + \",branch=\" + (branchOk ? \"ok\" : \"bad\");\n"
                "    }\n"
                "    @Mod.EventHandler\n"
                "    public void postInit(FMLPostInitializationEvent event) { LOG.append(\">postInit\"); }\n"
                "    @Mod.EventHandler\n"
                "    public void loadComplete(FMLLoadCompleteEvent event) { LOG.append(\">loadComplete\"); }\n"
                "    @Mod.EventHandler\n"
                "    public void serverStarting(FMLServerStartingEvent event) { LOG.append(\">serverStarting\"); }\n"
                "    @Mod.EventHandler\n"
                "    public void serverStopping(FMLServerStoppingEvent event) { LOG.append(\">serverStopping\"); }\n"
                "    @SubscribeEvent\n"
                "    public void onPing(PingEvent event) { busMessage = event.getMessage(); }\n"
                "    public String whoAmI() { return instance == this ? \"ok\" : \"bad\"; }\n"
                "    public static String report() {\n"
                "        return \"modid=\" + modId + \" lifecycle=\" + LOG + \" config=\" + configName + \" bus=\" + busMessage\n"
                "                + \" proxy=\" + proxyName + \" side=\" + sideName + \" watcher=\" + BusWatcher.seen\n"
                "                + \" registry=\" + registryName + \" netMsgs=\" + channelMessages\n"
                "                + \" inst=\" + (instance == null ? \"bad\" : instance.whoAmI()) + \"/\" + instanceModId\n"
                "                + \" cfg=\" + cfgSummary + \" loading=\" + loaderSummary\n"
                "                + \" shim=\" + shimSummary + \" event=\" + eventSummary;\n"
                "    }\n"
                "}\n"
            )
        },
        "probe": "demo.forgedemo.LegacyForgeDemo#report",
    },
]


def build_demo_mod(demo: dict, work: Path, out_dir: Path, repo: Path) -> None:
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
    print("demo legacy mod:", jar_path.relative_to(repo), f"({jar_path.stat().st_size} bytes)")


if __name__ == "__main__":
    raise SystemExit(main())