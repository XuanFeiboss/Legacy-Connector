#!/usr/bin/env python3
"""Smoke test of the Fabric 1.21.1 mod on a real Fabric dedicated server.

What it does
  1. Runs tools/fabric-1.21.1/build_fabric.py when the mod jar or the demo legacy jars are missing.
  2. Prepares build/fabric-server-test/: the Fabric server launcher jar for Minecraft 1.21.1 + Loader 0.20.1,
     eula=true, offline flat-world server.properties, mods/ (the mod jar + demo legacy jars).
  3. Starts the server headless (Java 21, -Xmx1200M), waits for "Done (".
  4. Checks the log for the translation layer lines and the two probe results:
       - 1.20.1 demo (Block)         -> net.minecraft.class_2248
       - 1.15.2 demo (UseOnContext)  -> net.minecraft.class_1838 (renamed to world/item/context/UseOnContext first)

Notes
  - Empty proxy environment variables (http_proxy= etc.) break Fabric's installer HTTP client, so they are
    stripped from the child environment.
  - Java's default truststore may not trust the network here; /etc/ssl/certs/java/cacerts is used when present.

Usage: python3 tools/fabric-1.21.1/smoke_server.py
"""
from __future__ import annotations

import os
import shutil
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

MC_VERSION = "1.21.1"
LOADER_VERSION = "0.20.1"
INSTALLER_VERSION = "1.1.2"
LAUNCHER_URL = f"https://meta.fabricmc.net/v2/versions/loader/{MC_VERSION}/{LOADER_VERSION}/{INSTALLER_VERSION}/server/jar"
JAVA_HOME = os.environ.get("JAVA_HOME")
TRUSTSTORE = "/etc/ssl/certs/java/cacerts"
EXPECT = [
    "[legacyconnector-fabric] translation layer loaded at preLaunch: single class rule 5899 classes",
    "[legacyconnector-fabric] member translation: ",
    "[legacyconnector-fabric] served legacydemoblock (legacy-demo-block-1.20.1.jar, mcversion 1.20.1): 1/1 classes remapped",
    "[legacyconnector-fabric] served legacydemocontext (legacy-demo-context-1.15.2.jar, mcversion 1.15.2): 1/1 classes remapped",
    "[legacyconnector-fabric] served legacydemoitem (legacy-demo-item-1.12.2.jar, mcversion 1.12.2): 1/1 classes remapped",
    "[legacyconnector-fabric] served legacydemomember (legacy-demo-member-1.12.2.jar, mcversion 1.12.2): 1/1 classes remapped",
    "probe demo.LegacyProbe#blockClassName -> net.minecraft.class_2248",
    "probe demo.old.OldContextProbe#contextClassName -> net.minecraft.class_1838",
    "probe demo.item.ItemProbe#itemStackClassName -> net.minecraft.class_1799",
    "probe demo.member.MemberProbe#floorOf -> floor(2.9)=2",
    "[legacyconnector-fabric] forge lifecycle: forgedemo (demo.forgedemo.LegacyForgeDemo, version 1.2, mcversion 1.12.2): preInit>init>postInit (3 handlers, 1 proxy fields on SERVER)",
    "probe demo.forgedemo.LegacyForgeDemo#report -> modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit config=forgedemo.cfg bus=hello-bus proxy=server-proxy side=SERVER watcher=sub:hello-bus registry=forgedemo:test_entry netMsgs=1",
    "forge event bus: 1 @Mod.EventBusSubscriber class(es) registered",
    "Done (",
]


def java_tool(name: str) -> str:
    if JAVA_HOME:
        cand = Path(JAVA_HOME) / "bin" / name
        if cand.exists():
            return str(cand)
    found = shutil.which(name)
    if not found:
        sys.exit(f"error: cannot find {name}; set JAVA_HOME to a JDK 21")
    return found


def main() -> int:
    repo = Path(__file__).resolve().parents[2]
    mod_jar = repo / "fabric-1.21.1" / "build" / "legacyconnector-fabric-1.21.1-0.1.0.jar"
    demo_dir = repo / "fabric-1.21.1" / "build" / "demo-mods"
    demos = ["legacy-demo-block-1.20.1.jar", "legacy-demo-context-1.15.2.jar", "legacy-demo-item-1.12.2.jar", "legacy-demo-member-1.12.2.jar", "legacy-demo-forge-1.12.2.jar"]
    if not mod_jar.exists() or any(not (demo_dir / d).exists() for d in demos):
        subprocess.run([sys.executable, str(repo / "tools" / "fabric-1.21.1" / "build_fabric.py")], check=True)

    server = repo / "build" / "fabric-server-test"
    mods = server / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    launcher = server / "fabric-server-launch.jar"
    if not launcher.exists():
        req = urllib.request.Request(LAUNCHER_URL, headers={"User-Agent": "legacyconnector-smoke/1"})
        with urllib.request.urlopen(req, timeout=120) as resp, open(launcher, "wb") as out:
            shutil.copyfileobj(resp, out)
    for p in list(mods.glob("*.jar")):
        p.unlink()
    shutil.copyfile(mod_jar, mods / mod_jar.name)
    for d in demos:
        shutil.copyfile(demo_dir / d, mods / d)
    (server / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    (server / "server.properties").write_text(
        "online-mode=false\nlevel-type=minecraft\\:flat\nview-distance=4\nsimulation-distance=4\n"
        "spawn-protection=0\nmax-players=1\nallow-nether=false\nmotd=legacy connector fabric smoke\n",
        encoding="utf-8",
    )
    shutil.rmtree(server / ".legacyconnector-fabric", ignore_errors=True)
    shutil.rmtree(server / "world", ignore_errors=True)

    env = {k: v for k, v in os.environ.items() if "proxy" not in k.lower() and k not in ("PROXY", "PROXY_SERVER")}
    cmd = [java_tool("java")]
    if Path(TRUSTSTORE).exists():
        cmd.append(f"-Djavax.net.ssl.trustStore={TRUSTSTORE}")
    cmd += ["-Xms256M", "-Xmx1200M", "-jar", str(launcher), "nogui"]
    log = server / "server.log"
    print("starting Fabric server (first run downloads the Minecraft server jar; may take a minute)...")
    with open(log, "wb") as out:
        proc = subprocess.Popen(cmd, cwd=server, env=env, stdout=out, stderr=subprocess.STDOUT)
        deadline = time.time() + 300
        text = ""
        while time.time() < deadline:
            time.sleep(2)
            text = log.read_text(encoding="utf-8", errors="replace") if log.exists() else ""
            if "Done (" in text or proc.poll() is not None:
                break
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=15)
            except subprocess.TimeoutExpired:
                proc.kill()
    missing = [line for line in EXPECT if line not in text]
    for line in EXPECT:
        print(("ok   " if line not in missing else "MISS ") + line)
    if missing:
        print("smoke test FAILED; see", log)
        return 1
    print("smoke test: ok")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())