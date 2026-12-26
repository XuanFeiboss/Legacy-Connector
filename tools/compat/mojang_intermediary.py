#!/usr/bin/env python3
"""Mojang official member (owner|name|desc) -> Fabric intermediary member name for Minecraft 1.21.1.

Built at Fabric jar build time by joining Mojang's 1.21.1 client.txt (Mojang -> obfuscated) with Yarn's
1.21.1 mergedv2 tiny (obfuscated -> intermediary) on the obfuscated owner, member name, and full JVM
descriptor. The output key is Mojang-official (owner|name|desc) so the remapper can look it up from a
canonical 1.21.1 owner/name/descriptor.

Usage: python3 tools/compat/mojang_intermediary.py <client.txt> <yarn.tiny> <out.tsv> [report.properties]
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

CLASS = re.compile(r"^(\S+) -> (\S+):$")
# ProGuard-style obfuscated member names (a, b, ..., zz9, and the a_ / c_ form Mojang gives interface
# methods inherited by a single implementor). Anything else was kept verbatim in the obfuscated jar, so the
# intermediary name of that member is the name itself and the Yarn tiny has no row for it.
_OBF_NAME = re.compile(r"[a-z]{1,3}\d{0,2}_?")
_OBJECT_METHODS = {"toString", "hashCode", "equals", "clone", "finalize", "wait", "notify", "notifyAll", "getClass"}


def _kept_name(obf_name: str) -> bool:
    """True when the obfuscated jar kept this member name (the intermediary name equals the name)."""
    if obf_name in ("<init>", "<clinit>") or obf_name in _OBJECT_METHODS:
        return False
    if obf_name.startswith(("lambda$", "access$")):
        return False
    return _OBF_NAME.fullmatch(obf_name) is None
METHOD = re.compile(r"^\s+(?:\d+:\d+:)?(\S+) (\S+)\((.*?)\)(?::\d+:\d+)? -> (\S+)$")
FIELD = re.compile(r"^\s+(\S+) (\S+) -> (\S+)$")


def _obf_desc(t: str, classes: dict[str, str]) -> str:
    dim = 0
    while t.endswith("[]"):
        dim += 1
        t = t[:-2]
    base = {
        "int": "I", "long": "J", "double": "D", "float": "F", "boolean": "Z",
        "byte": "B", "char": "C", "short": "S", "void": "V",
    }.get(t, "L" + classes.get(t, t.replace(".", "/")) + ";")
    return "[" * dim + base


def _mojang_desc(t: str) -> str:
    dim = 0
    while t.endswith("[]"):
        dim += 1
        t = t[:-2]
    base = {
        "int": "I", "long": "J", "double": "D", "float": "F", "boolean": "Z",
        "byte": "B", "char": "C", "short": "S", "void": "V",
    }.get(t, "L" + t.replace(".", "/") + ";")
    return "[" * dim + base


def generate(client_path: Path, tiny_text: str) -> tuple[dict[str, str], dict]:
    classes: dict[str, str] = {}  # Mojang dotted class -> obf slash class
    mojang_by_obf: dict[str, tuple[str, str, str]] = {}  # obfOwner|obfName|obfDesc -> (mojangOwner, mojangName, mojangDesc)
    current = None
    mojang_class_rows = mojang_method_rows = mojang_field_rows = 0
    # Two passes over client.txt: the class table is collected first, because a member line's descriptor
    # may reference a class that is declared further down the file (Mob's `lookControl` field is declared
    # before LookControl itself). A single streaming pass left those descriptors in Mojang notation, so
    # they never matched the obfuscated key of Yarn's tiny and the rows were silently dropped.
    lines = [line for line in client_path.read_text(encoding="utf-8").splitlines()
             if not line.startswith("#") and line.strip()]
    for line in lines:
        m = CLASS.match(line)
        if m:
            classes[m.group(1)] = m.group(2).replace(".", "/")
            mojang_class_rows += 1
    for line in lines:
        m = CLASS.match(line)
        if m:
            current = m.group(1)
            continue
        m = METHOD.match(line)
        if m:
            if current is None or current not in classes:
                continue
            name, ret, args, obf = m.group(2), m.group(1), m.group(3), m.group(4)
            obf_desc = "(" + "".join(_obf_desc(a, classes) for a in args.split(",") if a) + ")" + _obf_desc(ret, classes)
            mojang_desc = "(" + "".join(_mojang_desc(a) for a in args.split(",") if a) + ")" + _mojang_desc(ret)
            key = f"{classes[current]}|{obf}|{obf_desc}"
            mojang_by_obf[key] = (current.replace(".", "/"), name, mojang_desc)
            mojang_method_rows += 1
            continue
        m = FIELD.match(line)
        if m:
            if current is None or current not in classes:
                continue
            typ, name, obf = m.group(1), m.group(2), m.group(3)
            obf_desc = _obf_desc(typ, classes)
            mojang_desc = _mojang_desc(typ)
            key = f"{classes[current]}|{obf}|{obf_desc}"
            mojang_by_obf[key] = (current.replace(".", "/"), name, mojang_desc)
            mojang_field_rows += 1

    # Yarn mergedv2 tiny: c\tobf\tintermediary\tnamed ; \tm/\tf\tobfDesc\tobfName\tintermediaryName\tnamedName
    yarn_members: dict[str, str] = {}  # obfOwner|obfName|obfDesc -> intermediaryName
    obf_owner = None
    yarn_class_rows = yarn_method_rows = yarn_field_rows = 0
    for line in tiny_text.split("\n"):
        if not line:
            continue
        if line.startswith("c\t"):
            parts = line.split("\t")
            if len(parts) >= 3:
                obf_owner = parts[1]
                yarn_class_rows += 1
            continue
        if line.startswith(("\tm\t", "\tf\t")):
            # member lines are indented with a leading tab: ['', 'm'/'f', obfDesc, obfName, intermediaryName, namedName]
            parts = line.split("\t")
            if len(parts) < 6 or obf_owner is None:
                continue
            obf_desc, obf_name, intermediary = parts[2], parts[3], parts[4]
            yarn_members[f"{obf_owner}|{obf_name}|{obf_desc}"] = intermediary
            if line.startswith("\tm\t"):
                yarn_method_rows += 1
            else:
                yarn_field_rows += 1

    output: dict[str, str] = {}
    matched_methods = matched_fields = 0
    kept = 0
    for obf_key, (owner, name, desc) in mojang_by_obf.items():
        intermediary = yarn_members.get(obf_key)
        if intermediary is None:
            # Not in Yarn: when the obf jar kept the name (getString, LOGGER, GL_* constants, ...), the
            # intermediary jar keeps it too and the member is named by that kept name.
            obf_name = obf_key.split("|")[1]
            if not _kept_name(obf_name):
                continue
            intermediary = obf_name
            kept += 1
        key = f"{owner}|{name}|{desc}"
        prev = output.get(key)
        if prev is not None and prev != intermediary:
            raise SystemExit(f"conflicting intermediary names for {key}: {prev} vs {intermediary}")
        output[key] = intermediary
        if desc.startswith("("):
            matched_methods += 1
        else:
            matched_fields += 1

    if not output:
        raise SystemExit(f"no Mojang -> intermediary member mappings matched between {client_path} and the Yarn tiny")

    coverage = {
        "mojangClassRows": mojang_class_rows,
        "mojangMethodRows": mojang_method_rows,
        "mojangFieldRows": mojang_field_rows,
        "yarnClassRows": yarn_class_rows,
        "yarnMethodRows": yarn_method_rows,
        "yarnFieldRows": yarn_field_rows,
        "matchedMethods": matched_methods,
        "matchedFields": matched_fields,
        "keptNames": kept,
        "outputRows": len(output),
    }
    return output, coverage


def main() -> int:
    if len(sys.argv) < 4:
        raise SystemExit("usage: mojang_intermediary.py <client.txt> <yarn.tiny> <out.tsv> [report.properties]")
    client, yarn_path, out = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    if yarn_path.suffix == ".jar":
        import zipfile

        with zipfile.ZipFile(yarn_path) as z:
            tiny_text = z.read("mappings/mappings.tiny").decode("utf-8")
    else:
        tiny_text = yarn_path.read_text(encoding="utf-8")
    table, coverage = generate(client, tiny_text)
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write("# Mojang owner|name|descriptor\tintermediary member name (generated at build time, do not edit)\n")
        for key in sorted(table):
            f.write(f"{key}\t{table[key]}\n")
    if len(sys.argv) >= 5:
        Path(sys.argv[4]).parent.mkdir(parents=True, exist_ok=True)
        Path(sys.argv[4]).write_text("\n".join(f"{k}={v}" for k, v in coverage.items()) + "\n", encoding="utf-8")
    print(
        f"Mojang -> intermediary: {coverage['outputRows']} members "
        f"(methods {coverage['matchedMethods']}/{coverage['mojangMethodRows']}, "
        f"fields {coverage['matchedFields']}/{coverage['mojangFieldRows']}, "
        f"{coverage['keptNames']} kept-name rows)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
