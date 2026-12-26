#!/usr/bin/env python3
"""SRG member id (func_/field_) -> canonical 1.21.1 Mojang member name for 1.12.2 Forge mods.

Why this exists: a 1.12.2 Forge jar calls members by SRG id (func_76128_c). The first member-name
leg (srg_mojang.py) maps SRG -> Mojang 1.14.4 name; the host table is keyed on *canonical 1.21.1*
Mojang names (owner|name|descriptor). Members Mojang renamed between 1.14.4 and 1.21.1 therefore
miss. This script chains SRG -> intermediary (stable across versions) -> canonical 1.21.1 Mojang:

  1. 1.16.5 MCPConfig joined.tsrg: obf member -> SRG id (SRG ids are shared across 1.12.2..1.16.5).
  2. intermediary-1.16.5-v2 tiny (official -> intermediary): obf member -> intermediary member key
     interOwner|interName|interDescriptor (descriptor rewritten official -> intermediary).
  3. Mojang 1.21.1 client.txt + Yarn 1.21.1 mergedv2: intermediary member key -> canonical 1.21.1
     Mojang owner|name|descriptor (this is the same join as mojang_intermediary.py, keeping owner + desc).
  The same three steps are also run with 1.14.4 inputs (intermediary-1.14.4-v2) as a second route;
  a SRG id resolved by either route takes the canonical name.
  4. Fallback: SRG ids neither route resolves keep their 1.14.4 Mojang name from srg-mojang.tsv (given
     as an input) so coverage never shrinks below the old table.

Output rows: `srg_id TAB canonicalName`; when one SRG id names different members in different classes,
`srg_id@canonicalOwner TAB name` rows disambiguate (ambiguous ids whose owner resolves to several names,
or which only differ within one owner such as field_77170_d, keep the 1.14.4 name on the bare row).

Usage: python3 tools/compat/srg_canonical.py \
         <mcp_config-1.16.5.zip> <intermediary-1.16.5-v2.jar> \
         <mcp_config-1.14.4.zip> <intermediary-1.14.4-v2.jar> \
         <mojang-1.21.1-client.txt> <yarn-1.21.1-mergedv2.jar> \
         <srg-mojang.tsv (fallback)> <out.tsv> [report.properties]
"""
from __future__ import annotations

import re
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import mojang_intermediary as mi

CLASS = re.compile(r"^(\S+) -> (\S+):$")
SRG_METHOD = re.compile(r"^(m_\d+_|func_\d+_[A-Za-z]+_*)$")
SRG_FIELD = re.compile(r"^(f_\d+_|field_\d+_[A-Za-z]+_*)$")
OWNER_KEY = "@"


def rewrite_desc(desc: str, classes: dict[str, str]) -> str:
    """Rewrites every L<name>; in a JVM descriptor through classes (unknown names are kept)."""
    out: list[str] = []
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


def read_tsrg_rows(zip_path: Path) -> list[tuple[str, str, str, str, bool]]:
    """(srgId, obfOwner, obfName, obfDesc ('' for fields), isMethod) from an MCPConfig joined.tsrg (tsrg1)."""
    text = zipfile.ZipFile(zip_path).read("config/joined.tsrg").decode("utf-8")
    rows: list[tuple[str, str, str, str, bool]] = []
    cur: str | None = None
    for line in text.split("\n"):
        if not line:
            continue
        if line[0] != "\t":
            cur = line.split()[0]
            continue
        if cur is None:
            continue
        p = line[1:].split()
        if len(p) == 2 and SRG_FIELD.match(p[1]):
            rows.append((p[1], cur, p[0], "", False))
        elif len(p) == 3 and SRG_METHOD.match(p[2]):
            rows.append((p[2], cur, p[0], p[1], True))
    return rows


def read_intermediary_tiny(jar_path: Path) -> tuple[dict[str, str], dict[str, tuple[str, str, str]], dict[tuple[str, str], list[tuple[str, str, str]]]]:
    """official -> intermediary tiny v2 (2 namespaces): two-pass (class rows first, then members, so
    descriptors can be rewritten official -> intermediary). Returns (classes obf->inter,
    methods obfOwner|obfName|obfDesc -> (interOwner, interName, interDesc),
    fields (obfOwner, obfName) -> [(obfDesc, interOwner, interName)])."""
    lines = zipfile.ZipFile(jar_path).read("mappings/mappings.tiny").decode("utf-8").split("\n")
    classes: dict[str, str] = {}
    for line in lines:
        if line.startswith("c\t"):
            p = line.split("\t")
            classes[p[1]] = p[2]
    methods: dict[str, tuple[str, str, str]] = {}
    fields: dict[tuple[str, str], list[tuple[str, str, str]]] = {}
    cur: str | None = None
    for line in lines:
        if line.startswith("c\t"):
            cur = line.split("\t")[1]
            continue
        if cur is None or not line.startswith("\t") or cur not in classes:
            continue
        p = line.split("\t")
        if len(p) < 5:
            continue
        if p[1] == "m":
            methods[f"{cur}|{p[3]}|{p[2]}"] = (classes[cur], p[4], rewrite_desc(p[2], classes))
        elif p[1] == "f":
            fields.setdefault((cur, p[3]), []).append((p[2], classes[cur], p[4]))
    return classes, methods, fields


def srg_to_intermediary(tsrg_zip: Path, inter_jar: Path) -> tuple[dict[str, set[str]], dict[str, int]]:
    """SRG id -> set of intermediary member keys interOwner|interName|interDescriptor (1 route)."""
    classes, methods, fields = read_intermediary_tiny(inter_jar)
    rows = read_tsrg_rows(tsrg_zip)
    out: dict[str, set[str]] = {}
    stats = {"rows": len(rows), "methodHit": 0, "methodMiss": 0, "fieldHit": 0, "fieldMiss": 0, "fieldAmbiguous": 0}
    for srg, owner, name, desc, is_method in rows:
        if is_method:
            v = methods.get(f"{owner}|{name}|{desc}")
            if v is None:
                stats["methodMiss"] += 1
                continue
            stats["methodHit"] += 1
            out.setdefault(srg, set()).add(f"{v[0]}|{v[1]}|{v[2]}")
        else:
            lst = fields.get((owner, name))
            if not lst:
                stats["fieldMiss"] += 1
                continue
            if len(lst) > 1:
                stats["fieldAmbiguous"] += 1
                continue
            fdesc, iowner, iname = lst[0]
            stats["fieldHit"] += 1
            out.setdefault(srg, set()).add(f"{iowner}|{iname}|{rewrite_desc(fdesc, classes)}")
    return out, stats


def canonical_1_21_1_by_intermediary(client_1211: Path, yarn_1211_jar: Path) -> tuple[dict[str, str], dict[str, tuple[str, str, str]]]:
    """intermediary member key -> canonical 1.21.1 Mojang owner|name|desc, and the reverse
    (canonical key -> intermediary key). Same join as mojang_intermediary.py but keeps all three parts."""
    # Yarn 1.21.1 mergedv2 (official intermediary named), two-pass for descriptor rewriting.
    lines = zipfile.ZipFile(yarn_1211_jar).read("mappings/mappings.tiny").decode("utf-8").split("\n")
    classes: dict[str, str] = {}
    for line in lines:
        if line.startswith("c\t"):
            p = line.split("\t")
            classes[p[1]] = p[2]
    method_rows: dict[str, tuple[str, str, str]] = {}
    field_rows: dict[tuple[str, str], list[tuple[str, str, str]]] = {}
    cur: str | None = None
    for line in lines:
        if line.startswith("c\t"):
            cur = line.split("\t")[1]
            continue
        if cur is None or not line.startswith("\t") or cur not in classes:
            continue
        p = line.split("\t")
        if len(p) >= 6 and p[1] == "m":
            method_rows[f"{cur}|{p[3]}|{p[2]}"] = (classes[cur], p[4], rewrite_desc(p[2], classes))
        elif len(p) >= 5 and p[1] == "f":
            field_rows.setdefault((cur, p[3]), []).append((p[2], classes[cur], p[4]))

    # Mojang 1.21.1 client.txt: obf owner|name|obfDesc -> (kind, mojangOwner, mojangName, mojangDesc)
    # Two passes: collect every class name first, because a member line's descriptor may name a class
    # declared later in the file. A single streaming pass left those descriptors in Mojang notation, so
    # they missed the obfuscated Yarn key and the SRG id fell back to its stale 1.14.4 name.
    mojang_classes: dict[str, str] = {}   # Mojang dotted class -> obf slash class
    obf_members: dict[str, tuple[str, str, str, str]] = {}
    current: str | None = None
    client_lines = [line for line in Path(client_1211).read_text(encoding="utf-8").splitlines()
                    if not line.startswith("#") and line.strip()]
    for line in client_lines:
        m = CLASS.match(line)
        if m:
            mojang_classes[m.group(1)] = m.group(2).replace(".", "/")
    for line in client_lines:
        m = CLASS.match(line)
        if m:
            current = m.group(1)
            continue
        if current is None or current not in mojang_classes:
            continue
        obf_owner = mojang_classes[current]
        owner_slash = current.replace(".", "/")
        m = mi.METHOD.match(line)
        if m:
            name, ret, args, obf = m.group(2), m.group(1), m.group(3), m.group(4)
            obf_desc = "(" + "".join(mi._obf_desc(a, mojang_classes) for a in args.split(",") if a) + ")" + mi._obf_desc(ret, mojang_classes)
            mojang_desc = "(" + "".join(mi._mojang_desc(a) for a in args.split(",") if a) + ")" + mi._mojang_desc(ret)
            obf_members[f"{obf_owner}|{obf}|{obf_desc}"] = ("m", owner_slash, name, mojang_desc)
            continue
        m = mi.FIELD.match(line)
        if m:
            typ, name, obf = m.group(1), m.group(2), m.group(3)
            obf_members[f"{obf_owner}|{obf}|{mi._obf_desc(typ, mojang_classes)}"] = ("f", owner_slash, name, mi._mojang_desc(typ))

    inter_to_canon: dict[str, str] = {}
    canon_to_inter: dict[str, str] = {}
    for key, (iowner, iname, idesc) in method_rows.items():
        e = obf_members.get(key)
        if e and e[0] == "m":
            ck = f"{e[1]}|{e[2]}|{e[3]}"
            ik = f"{iowner}|{iname}|{idesc}"
            inter_to_canon[ik] = ck
            canon_to_inter[ck] = ik
    for (owner, name), lst in field_rows.items():
        for fdesc, iowner, iname in lst:
            e = obf_members.get(f"{owner}|{name}|{fdesc}")
            if e and e[0] == "f":
                ck = f"{e[1]}|{e[2]}|{e[3]}"
                ik = f"{iowner}|{iname}|{rewrite_desc(fdesc, classes)}"
                inter_to_canon[ik] = ck
                canon_to_inter[ck] = ik
    return inter_to_canon, canon_to_inter


def read_srg_mojang(path: Path) -> dict[str, str]:
    out: dict[str, str] = {}
    for line in open(path, encoding="utf-8"):
        if line.startswith("#") or "\t" not in line:
            continue
        k, v = line.rstrip("\n").split("\t", 1)
        out[k] = v
    return out


def main() -> int:
    if len(sys.argv) < 9:
        print(__doc__)
        return 2
    (tsrg16, inter16, tsrg14, inter14, client1211, yarn1211, srg_mojang_tsv, out_tsv) = [Path(a) for a in sys.argv[1:9]]
    report = Path(sys.argv[9]) if len(sys.argv) >= 10 else None

    inter_to_canon, _ = canonical_1_21_1_by_intermediary(client1211, yarn1211)
    print(f"canonical 1.21.1: {len(inter_to_canon)} intermediary member keys -> canonical owner|name|descriptor")

    routes = [("1.16.5", tsrg16, inter16), ("1.14.4", tsrg14, inter14)]
    by_srg: dict[str, set[tuple[str, str]]] = {}  # srg -> {(canonicalOwner, canonicalName)}
    route_stats = {}
    for label, tsrg, inter in routes:
        srg_inter, st = srg_to_intermediary(tsrg, inter)
        linked = 0
        for srg, iks in srg_inter.items():
            for ik in iks:
                ck = inter_to_canon.get(ik)
                if ck:
                    owner, name, _desc = ck.split("|", 2)
                    by_srg.setdefault(srg, set()).add((owner, name))
            if any(ik in inter_to_canon for ik in iks):
                linked += 1
        st["srgIds"] = len(srg_inter)
        st["linkedToCanonical"] = linked
        route_stats[label] = st
        print(f"route {label}: {st}")

    fallback = read_srg_mojang(srg_mojang_tsv)

    # Merge: route-resolved names first, fallback (1.14.4 Mojang) names for the rest.
    # An SRG id is keyed by obf name (+descriptor), not by class, so one id can name several different
    # members (e.g. field_77170_d = LevelSettings.hardcore and LevelSettings.allowCommands in 1.16.5).
    # For such an id the bare row keeps the 1.14.4 name when there is one (the name the old table gave
    # and 1.12.2 bytecode was compiled against), and owner-qualified rows are only written for owners
    # that resolve to exactly one name (rows with an ambiguous owner are left to the bare row).
    rows: dict[str, str] = {}
    conflicts = 0
    canonical_new = 0
    renamed_vs_1414 = 0
    for srg in sorted(set(by_srg) | {k for k in fallback if OWNER_KEY not in k}):
        names = sorted(by_srg.get(srg, set()))
        if names:
            distinct = {n for _o, n in names}
            if len(names) == 1:
                rows[srg] = names[0][1]
            elif srg in fallback and fallback[srg] in distinct:
                rows[srg] = fallback[srg]
            else:
                rows[srg] = names[0][1]
            canonical_new += 1
            if srg in fallback and fallback[srg] != rows[srg]:
                renamed_vs_1414 += 1
            if len(distinct) > 1 or len(names) > 1:
                conflicts += 1
                per_owner: dict[str, set[str]] = {}
                for owner, name in names:
                    per_owner.setdefault(owner, set()).add(name)
                for owner, owner_names in per_owner.items():
                    if len(owner_names) == 1:
                        rows[f"{srg}{OWNER_KEY}{owner}"] = next(iter(owner_names))
        else:
            if srg in fallback:
                rows[srg] = fallback[srg]

    out_tsv.parent.mkdir(parents=True, exist_ok=True)
    with open(out_tsv, "w", encoding="utf-8", newline="\n") as f:
        f.write("# SRG member id (func_/field_)\tcanonical 1.21.1 Mojang member name (generated by tools/compat/srg_canonical.py, do not edit)\n")
        f.write("# srg@canonicalOwner rows disambiguate SRG ids that name different members in different classes\n")
        for k in sorted(rows, key=lambda s: (s.lstrip("fm"), s)):
            f.write(f"{k}\t{rows[k]}\n")
    summary = {
        "intermediateKeys": len(inter_to_canon),
        "rows": len(rows),
        "routeResolvedCanonical": canonical_new,
        "canonicalNamesDifferingFrom1414": renamed_vs_1414,
        "conflictIds": conflicts,
        "fallbackRows": sum(1 for k in rows if OWNER_KEY not in k and k not in by_srg),
    }
    for label, st in route_stats.items():
        for k, v in st.items():
            summary[f"{label}.{k}"] = v
    print("summary: " + ", ".join(f"{k}={v}" for k, v in summary.items()))
    if report:
        report.parent.mkdir(parents=True, exist_ok=True)
        report.write_text("\n".join(f"{k}={v}" for k, v in summary.items()) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())