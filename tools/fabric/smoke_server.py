#!/usr/bin/env python3
"""Smoke test of a Fabric host jar of the Legacy Connector mod on a real Fabric dedicated server.

One script for every Minecraft host version the mod is built for (1.21.1, 1.21.11, ...).

What it does
  1. Runs tools/fabric/build_fabric.py --mc <mc> when the host jar or the demo legacy jars are missing.
  2. Prepares build/fabric-server-test-<mc>/: the Fabric server launcher jar for Minecraft <mc> + Loader 0.20.1,
     eula=true, offline flat-world server.properties, mods/ (the host jar + demo legacy jars).
  3. Starts the server headless (Java 21, -Xmx1200M), waits for "Done (".
  4. Checks the log for the translation layer lines and the probe results. The probes end in the same
     intermediary names on every host (intermediary ids are stable across Minecraft versions):
       - 1.20.1 demo (Block)         -> net.minecraft.class_2248
       - 1.15.2 demo (UseOnContext)  -> net.minecraft.class_1838 (renamed to world/item/context/UseOnContext first)
       - 1.12.2 demo (ItemStack)     -> net.minecraft.class_1799
       - 1.12.2 member demo (MathHelper.floor) -> method_15357 (called: floor(2.9)=2)
       - 1.12.2 Forge demo (@Mod lifecycle, event bus, registry, network) -> report line

Notes
  - Empty proxy environment variables (http_proxy= etc.) break Fabric's installer HTTP client, so they are
    stripped from the child environment.
  - Java's default truststore may not trust the network here; /etc/ssl/certs/java/cacerts is used when present.

Real 1.12.2 mods: --extra-jar PATH copies a (downloaded) third-party legacy Forge jar into mods/ next to
the demo jars, and --expect TEXT adds a log substring to check (repeat both as needed); the jars are not
part of this repository. Example (AI Improvements 1.12.2 from Modrinth):
  python3 tools/fabric/smoke_server.py --mc 1.21.1 \
      --extra-jar /tmp/realmods/ai-improvements.jar \
      --expect "[legacyconnector-fabric] served AI-Improvements (ai-improvements.jar, mcversion 1.12.2):"

Usage: python3 tools/fabric/smoke_server.py [--mc 1.21.11] [--extra-jar PATH]... [--expect TEXT]...
       (default: 1.21.1)
"""
from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

LOADER_VERSION = "0.20.1"
INSTALLER_VERSION = "1.1.2"
JAVA_HOME = os.environ.get("JAVA_HOME")
TRUSTSTORE = "/etc/ssl/certs/java/cacerts"
EXPECT = [
    "[legacyconnector-fabric] translation layer loaded at preLaunch: single class rule 5921 classes",
    "[legacyconnector-fabric] member translation: ",
    "[legacyconnector-fabric] served legacydemoblock (legacy-demo-block-1.20.1.jar, mcversion 1.20.1): 1/1 classes remapped",
    "[legacyconnector-fabric] served legacydemocontext (legacy-demo-context-1.15.2.jar, mcversion 1.15.2): 1/1 classes remapped",
    "[legacyconnector-fabric] served legacydemoitem (legacy-demo-item-1.12.2.jar, mcversion 1.12.2): 1/1 classes remapped",
    "[legacyconnector-fabric] served legacydemomember (legacy-demo-member-1.12.2.jar, mcversion 1.12.2): 1/1 classes remapped",
    "probe demo.LegacyProbe#blockClassName -> net.minecraft.class_2248",
    "probe demo.old.OldContextProbe#contextClassName -> net.minecraft.class_1838",
    "probe demo.item.ItemProbe#itemStackClassName -> net.minecraft.class_1799",
    "probe demo.member.MemberProbe#floorOf -> floor(2.9)=2",
    "probe demo.member.MemberProbe#roundUpOf -> roundUp(5,4)=8",
    "[legacyconnector-fabric] forge lifecycle: forgedemo (demo.forgedemo.LegacyForgeDemo, version 1.2, mcversion 1.12.2): preInit>init>postInit>loadComplete>serverStarting (6 handlers, 1 proxy fields, 2 instance fields on SERVER)",
    "probe demo.forgedemo.LegacyForgeDemo#report -> modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit>loadComplete>serverStarting config=forgedemo.cfg bus=hello-bus proxy=server-proxy side=SERVER watcher=sub:hello-bus registry=forgedemo:test_entry netMsgs=1 inst=ok/forgedemo cfg=answer=42,enabled=true loading=true/false/true shim=forge=14.23,nbt=10,clouds=true,self=forgedemo@1.0,mc=ok,bus=true,evside=SERVER,src=legacy-demo-forge-1.12.2.jar event=seen=1,keys=2,iter=2,value=ok,branch=ok",
    "forgedemo preInit: side=SERVER",
    "forge event bus: ",
    "@Mod.EventBusSubscriber class(es) registered",
    "Done (",
]
DEMOS = [
    "legacy-demo-block-1.20.1.jar",
    "legacy-demo-context-1.15.2.jar",
    "legacy-demo-item-1.12.2.jar",
    "legacy-demo-member-1.12.2.jar",
    "legacy-demo-forge-1.12.2.jar",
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
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--mc", default="1.21.1", help="Minecraft host version to smoke test (default: 1.21.1)")
    ap.add_argument("--extra-jar", action="append", default=[], metavar="PATH",
                    help="legacy Forge jar to copy into mods/ alongside the demo jars (repeatable; not from this repo)")
    ap.add_argument("--expect", action="append", default=[], metavar="TEXT",
                    help="additional log substring the run must contain (repeatable)")
    ap.add_argument("--expect-file", action="append", default=[], metavar="PATH",
                    help="file (relative to the test server directory) the run must have written, non-empty (repeatable)")
    args = ap.parse_args()
    extra_jars = [Path(p).resolve() for p in args.extra_jar]
    for jar in extra_jars:
        if not jar.is_file():
            sys.exit(f"error: --extra-jar {jar} does not exist")
    mc: str = args.mc
    repo = Path(__file__).resolve().parents[2]
    launcher_url = f"https://meta.fabricmc.net/v2/versions/loader/{mc}/{LOADER_VERSION}/{INSTALLER_VERSION}/server/jar"
    mod_jar = repo / "fabric" / "build" / f"legacyconnector-fabric-{mc}-0.1.0.jar"
    demo_dir = repo / "build" / f"fabric-{mc}" / "demo-mods"
    if not mod_jar.exists() or any(not (demo_dir / d).exists() for d in DEMOS):
        subprocess.run([sys.executable, str(repo / "tools" / "fabric" / "build_fabric.py"), "--mc", mc], check=True)

    server = repo / "build" / f"fabric-server-test-{mc}"
    mods = server / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    launcher = server / "fabric-server-launch.jar"
    if not launcher.exists():
        req = urllib.request.Request(launcher_url, headers={"User-Agent": "legacyconnector-smoke/1"})
        with urllib.request.urlopen(req, timeout=120) as resp, open(launcher, "wb") as out:
            shutil.copyfileobj(resp, out)
    for p in list(mods.glob("*.jar")):
        p.unlink()
    shutil.copyfile(mod_jar, mods / mod_jar.name)
    for d in DEMOS:
        shutil.copyfile(demo_dir / d, mods / d)
    for jar in extra_jars:
        shutil.copyfile(jar, mods / jar.name)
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
    print(f"starting Fabric {mc} server (first run downloads the Minecraft {mc} server jar; may take a minute)...")
    with open(log, "wb") as out:
        proc = subprocess.Popen(cmd, cwd=server, env=env, stdout=out, stderr=subprocess.STDOUT)
        deadline = time.time() + 420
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
            # re-read after the stop: JVM shutdown hooks (the Forge serverStopping stage) log during termination
            text = log.read_text(encoding="utf-8", errors="replace")
    expected = list(EXPECT) + list(args.expect)
    expected.insert(1, f"host Fabric {mc} (intermediary)")
    missing = [line for line in expected if line not in text]
    for line in expected:
        print(("ok   " if line not in missing else "MISS ") + line)
    for rel in args.expect_file:
        written = server / rel
        ok = written.is_file() and written.stat().st_size > 0
        print(("ok   file " if ok else "MISS file ") + rel)
        if not ok:
            missing.append(rel)
    if missing:
        print("smoke test FAILED; see", log)
        return 1
    print(f"smoke test ({mc}): ok")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())