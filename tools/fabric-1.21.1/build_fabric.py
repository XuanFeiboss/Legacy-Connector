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
    "forward/1.13.2/mc-classes.tsv",
    "forward/1.14.4/mc-classes.tsv",
    "forward/1.15.2/mc-classes.tsv",
    "forward/1.16.5/mc-classes.tsv",
    "forward/1.17.1/mc-classes.tsv",
    "forward/1.18.2/mc-classes.tsv",
    "forward/1.19.2/mc-classes.tsv",
    "forward/1.20.1/mc-classes.tsv",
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
    for rel in RULE_TABLES:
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
    return 0


if __name__ == "__main__":
    raise SystemExit(main())