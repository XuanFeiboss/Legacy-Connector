#!/usr/bin/env python3
"""Python port of SrgMojangTable.generateDetailed: MCPConfig joined.tsrg + Mojang client.txt
-> SRG member id (func_/field_) -> Mojang member name.

Used for the Fabric member-name leg: a 1.12.2 jar's SRG member ids are joined through
MCPConfig 1.14.4 (the same SRG ids, the version right at the MCP->Mojang transition) against
Mojang's 1.14.4 client.txt to produce the readable member name. The Mojang->intermediary leg is
built separately from Yarn at Fabric jar build time.

Usage: python3 tools/compat/srg_mojang.py <joined.tsrg> <client.txt> <out.tsv> [report.properties]
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

CLASS = re.compile(r"^(\S+) -> (\S+):$")
METHOD = re.compile(r"^\s+(?:\d+:\d+:)?(\S+) (\S+)\((.*?)\)(?::\d+:\d+)? -> (\S+)$")
FIELD = re.compile(r"^\s+(\S+) (\S+) -> (\S+)$")
SRG_METHOD = re.compile(r"^(m_\d+_|func_\d+_[A-Za-z]+_*)$")
SRG_FIELD = re.compile(r"^(f_\d+_|field_\d+_[A-Za-z]+_*)$")

# A bare SRG id can name different methods in different classes in 1.14.4 (e.g. func_175456_n):
# the bare id keeps the first name, and every owner also gets an "id@mojangOwner" row.
OWNER_KEY = "@"


def _desc(t: str, classes: dict[str, str]) -> str:
    dim = 0
    while t.endswith("[]"):
        dim += 1
        t = t[:-2]
    base = {
        "int": "I", "long": "J", "double": "D", "float": "F", "boolean": "Z",
        "byte": "B", "char": "C", "short": "S", "void": "V",
    }.get(t, "L" + classes.get(t, t.replace(".", "/")) + ";")
    return "[" * dim + base


def generate(tsrg_path: Path, mojang_path: Path) -> tuple[dict[str, str], dict]:
    if not tsrg_path.is_file():
        raise SystemExit(f"missing joined.tsrg: {tsrg_path}")
    if not mojang_path.is_file():
        raise SystemExit(f"missing client.txt: {mojang_path}")

    # 1. Mojang client.txt: Mojang dotted class -> obf slash class; obf member -> Mojang member name.
    classes: dict[str, str] = {}        # Mojang dotted class -> obf slash class
    obf_to_mojang: dict[str, str] = {}  # obf slash class -> Mojang slash class
    members: dict[str, str] = {}        # obfClass|obfName|descriptor -> Mojang name
    current_class = None
    mojang_class_rows = mojang_method_rows = mojang_field_rows = 0
    with open(mojang_path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            m = CLASS.match(line)
            if m:
                current_class = m.group(1)
                obf = m.group(2).replace(".", "/")
                prev = classes.get(current_class)
                if prev is not None and prev != obf:
                    raise SystemExit(f"conflicting Mojang class mappings for {current_class}: {prev} vs {obf}")
                classes[current_class] = obf
                obf_to_mojang[obf] = current_class.replace(".", "/")
                mojang_class_rows += 1
                continue
            m = METHOD.match(line)
            if m:
                if current_class is None:
                    raise SystemExit(f"Mojang method mapping before a class row: {line}")
                obf_class = classes.get(current_class)
                if obf_class is None:
                    continue
                name, ret, args, obf = m.group(2), m.group(1), m.group(3), m.group(4)
                desc = "(" + "".join(_desc(a, classes) for a in args.split(",") if a) + ")" + _desc(ret, classes)
                key = f"{obf_class}|{obf}|{desc}"
                prev = members.get(key)
                if prev is not None and prev != name:
                    raise SystemExit(f"conflicting Mojang member mappings for {key}: {prev} vs {name}")
                members[key] = name
                mojang_method_rows += 1
                continue
            m = FIELD.match(line)
            if m:
                if current_class is None:
                    raise SystemExit(f"Mojang field mapping before a class row: {line}")
                obf_class = classes.get(current_class)
                if obf_class is None:
                    continue
                name, obf = m.group(2), m.group(3)
                key = f"{obf_class}|{obf}|"
                prev = members.get(key)
                if prev is not None and prev != name:
                    raise SystemExit(f"conflicting Mojang member mappings for {key}: {prev} vs {name}")
                members[key] = name
                mojang_field_rows += 1

    # 2. joined.tsrg (tsrg1): obfClass MCPClass; \tobfName SRGid (field) / \tobfName obfDesc SRGid (method).
    output: dict[str, str] = {}
    first_owner: dict[str, str] = {}
    conflicts: dict[str, dict[str, str]] = {}
    obf_class = None
    mcp_classes: dict[str, str] = {}
    joined_class_rows = joined_method_rows = joined_field_rows = 0
    matched_methods = matched_fields = duplicate_srg_ids = 0
    with open(tsrg_path, encoding="utf-8") as f:
        first_line = f.readline()
    tsrg1 = not first_line.startswith("tsrg2")
    with open(tsrg_path, encoding="utf-8") as f:
        for line_no, line in enumerate(f, 1):
            if not line.strip() or line.startswith("tsrg2"):
                continue
            if not line.startswith("\t"):
                parts = line.strip().split()
                if not parts:
                    raise SystemExit(f"malformed tsrg class row at line {line_no}")
                obf_class = parts[0]
                if tsrg1 and len(parts) > 1:
                    mcp_classes[obf_class] = parts[1]
                joined_class_rows += 1
                continue

            parts = line.strip().split()
            srg = readable = None
            method = False
            if tsrg1 and len(parts) == 2 and SRG_FIELD.match(parts[1]):
                method = False
                srg = parts[1]
                readable = members.get(f"{obf_class}|{parts[0]}|")
                joined_field_rows += 1
            elif tsrg1 and len(parts) == 3 and SRG_METHOD.match(parts[2]):
                method = True
                srg = parts[2]
                readable = members.get(f"{obf_class}|{parts[0]}|{parts[1]}")
                joined_method_rows += 1
            elif len(parts) == 3 and SRG_FIELD.match(parts[1]):
                method = False
                srg = parts[1]
                readable = members.get(f"{obf_class}|{parts[0]}|")
                joined_field_rows += 1
            elif len(parts) == 4 and SRG_METHOD.match(parts[2]):
                method = True
                srg = parts[2]
                readable = members.get(f"{obf_class}|{parts[0]}|{parts[1]}")
                joined_method_rows += 1
            else:
                continue

            if readable is None:
                continue
            # @owner rows are keyed by the Mojang owner so the remapper can disambiguate by canonical name.
            owner = obf_to_mojang.get(obf_class, obf_class)
            prev = output.get(srg)
            if prev is None:
                output[srg] = readable
                first_owner[srg] = owner
            if prev is not None:
                if prev != readable:
                    by_owner = conflicts.setdefault(srg, {})
                    by_owner.setdefault(first_owner[srg], prev)
                    by_owner[owner] = readable
                duplicate_srg_ids += 1
            if method:
                matched_methods += 1
            else:
                matched_fields += 1

    if not output:
        raise SystemExit(f"no SRG -> Mojang member mappings matched between {tsrg_path} and {mojang_path}")

    for srg, by_owner in sorted(conflicts.items()):
        for owner, name in sorted(by_owner.items()):
            output[f"{srg}{OWNER_KEY}{owner}"] = name

    coverage = {
        "mojangClassRows": mojang_class_rows,
        "mojangMethodRows": mojang_method_rows,
        "mojangFieldRows": mojang_field_rows,
        "joinedClassRows": joined_class_rows,
        "joinedMethodRows": joined_method_rows,
        "joinedFieldRows": joined_field_rows,
        "matchedMethods": matched_methods,
        "matchedFields": matched_fields,
        "duplicateSrgIds": duplicate_srg_ids,
        "conflicts": len(conflicts),
        "outputRows": len(output),
    }
    return output, coverage


def main() -> int:
    if len(sys.argv) < 4:
        raise SystemExit("usage: srg_mojang.py <joined.tsrg> <client.txt> <out.tsv> [report.properties]")
    tsrg, mojang, out = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    table, coverage = generate(tsrg, mojang)
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write("# SRG member id (func_/field_)\tMojang member name (1.14.4)\n")
        for srg in sorted(table, key=lambda s: (s.lstrip("fm"), s)):
            f.write(f"{srg}\t{table[srg]}\n")
    if len(sys.argv) >= 5:
        report = Path(sys.argv[4])
        report.parent.mkdir(parents=True, exist_ok=True)
        report.write_text("\n".join(f"{k}={v}" for k, v in coverage.items()) + "\n", encoding="utf-8")
    print(
        f"SRG -> Mojang: {coverage['outputRows']} rows "
        f"(methods {coverage['matchedMethods']}/{coverage['joinedMethodRows']}, "
        f"fields {coverage['matchedFields']}/{coverage['joinedFieldRows']}, "
        f"{coverage['conflicts']} conflicting ids)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
