#!/usr/bin/env python3
"""Canonical 1.21.1 class hierarchy (class -> direct supertypes) for inherited member lookup.

A 1.12.2 Forge mod references inherited Minecraft members through a subclass
({@code class_1308.field_70125_A} = Mob.xRot, declared on Entity; {@code class_1937.getBlockEntity},
declared on the BlockGetter interface). The host member table is keyed on the declaring owner
(owner|name|descriptor), so the Fabric member leg walks the canonical superclass/interface chain of the
owner instead of giving up when the direct key is missing.

This script writes that chain table. Inputs:
  * the vanilla 1.21.1 server jar (bundled jar or inner server jar): each class's this_class / super_class /
    interfaces read straight from the class file header (no ASM needed);
  * Mojang 1.21.1 client mappings (official class name <-> obfuscated name) and Yarn 1.21.1 mergedv2 tiny
    (obfuscated class name -> intermediary) - the same pair that names the canonical class table;
  * optionally the canonical class table (host-intermediary.tsv) to keep only classes the rule knows.

Output rows: `canonicalClass TAB directSupertype[,directSupertype...]` (superclass first, then interfaces;
supertypes that are not canonical Minecraft classes are dropped). Usage:
  python3 tools/compat/host_supers.py <server-1.21.1.jar> <client-mappings-1.21.1.txt> <yarn-mergedv2.jar>
      <out.tsv> [host-intermediary.tsv] [extra-jar ...]

Pass the 1.21.1 client jar as an extra jar so client-only classes (LocalPlayer -> AbstractClientPlayer ->
Player) get a chain too: the dedicated server jar does not carry them, and 1.12.2 mods reference those
classes (client event handlers, ClientPlayerEntity fields such as experienceLevel / motionY).
"""
from __future__ import annotations

import io
import re
import struct
import sys
import zipfile
from pathlib import Path

CLASS = re.compile(r"^(\S+) -> (\S+):$")


def class_header(data: bytes) -> tuple[str, str | None, list[str]]:
    """(thisName, superName, interfaceNames) from a class file's constant pool + header."""
    assert data[:4] == b"\xca\xfe\xba\xbe", "not a class file"
    count = struct.unpack_from(">H", data, 8)[0]
    pos = 10
    utf8: dict[int, str] = {}
    class_name_idx: dict[int, int] = {}
    i = 1
    while i < count:
        tag = data[pos]
        pos += 1
        if tag == 1:  # Utf8
            n = struct.unpack_from(">H", data, pos)[0]
            pos += 2
            utf8[i] = data[pos : pos + n].decode("utf-8", "replace")
            pos += n
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            i += 1
        elif tag in (7, 8, 16, 19, 20):
            if tag == 7:
                class_name_idx[i] = struct.unpack_from(">H", data, pos)[0]
            pos += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            pos += 4
        elif tag == 15:
            pos += 3
        else:
            raise ValueError(f"constant pool tag {tag}")
        i += 1
    _access, this_idx, super_idx, n_ifaces = struct.unpack_from(">HHHH", data, pos)
    pos += 8
    ifaces = list(struct.unpack_from(f">{n_ifaces}H", data, pos)) if n_ifaces else []
    this_name = utf8[class_name_idx[this_idx]]
    super_name = utf8[class_name_idx[super_idx]] if super_idx else None
    return this_name, super_name, [utf8[class_name_idx[x]] for x in ifaces]


def open_server_classes(server_jar: Path) -> dict[str, bytes]:
    """obf class name ('btp') -> class bytes, from a bundler jar or a plain server jar."""
    with zipfile.ZipFile(server_jar) as outer:
        names = outer.namelist()
        inner_names = [n for n in names if n.startswith("META-INF/versions/") and n.endswith(".jar")]
        if inner_names:
            inner = zipfile.ZipFile(io.BytesIO(outer.read(inner_names[0])))
        else:
            inner = outer
        out: dict[str, bytes] = {}
        for n in inner.namelist():
            if n.endswith(".class") and not n.startswith("META-INF/"):
                out[n[: -len(".class")]] = inner.read(n)
        return out


def main() -> int:
    if len(sys.argv) < 5:
        raise SystemExit(__doc__)
    server_jar, client_txt, yarn_jar, out_path = (Path(a) for a in sys.argv[1:5])
    known: set[str] | None = None
    extra_jars: list[Path] = []
    if len(sys.argv) >= 6 and sys.argv[5] != "-":
        known = set()
        for line in Path(sys.argv[5]).read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#"):
                known.add(line.split("\t", 1)[0])
    if len(sys.argv) >= 7:
        extra_jars = [Path(a) for a in sys.argv[6:]]

    mojang_by_obf: dict[str, str] = {}
    for line in client_txt.read_text(encoding="utf-8").splitlines():
        m = CLASS.match(line)
        if m:
            mojang_by_obf[m.group(2).replace(".", "/")] = m.group(1).replace(".", "/")

    obf_to_inter: dict[str, str] = {}
    tiny = zipfile.ZipFile(yarn_jar).read("mappings/mappings.tiny").decode("utf-8")
    for line in tiny.split("\n"):
        if line.startswith("c\t"):
            parts = line.split("\t")
            if len(parts) >= 3:
                obf_to_inter[parts[1]] = parts[2]

    classes = open_server_classes(server_jar)
    for extra in extra_jars:
        for obf_name, data in open_server_classes(extra).items():
            classes.setdefault(obf_name, data)
    rows: dict[str, list[str]] = {}
    parsed = skipped = 0
    for obf_name, data in classes.items():
        mojang = mojang_by_obf.get(obf_name)
        if mojang is None or obf_name not in obf_to_inter:
            continue
        if known is not None and mojang not in known:
            continue
        try:
            _this, super_name, ifaces = class_header(data)
        except Exception:
            skipped += 1
            continue
        parsed += 1
        supers: list[str] = []
        for raw in ([super_name] if super_name else []) + ifaces:
            canon = mojang_by_obf.get(raw)
            if canon is None or canon == mojang:
                continue
            if known is not None and canon not in known:
                continue
            if canon not in supers:
                supers.append(canon)
        rows[mojang] = supers

    out_path.parent.mkdir(parents=True, exist_ok=True)
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("# canonical 1.21.1 class\tdirect supertypes (superclass first, then interfaces), comma separated\n")
        f.write("# generated by tools/compat/host_supers.py from the 1.21.1 server jar + Mojang client mappings + Yarn\n")
        for name in sorted(rows):
            f.write(f"{name}\t{','.join(rows[name])}\n")
    print(f"host supers: {len(rows)} classes (parsed {parsed}, unreadable {skipped}) -> {out_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())