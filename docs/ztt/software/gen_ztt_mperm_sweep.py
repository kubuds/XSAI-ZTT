#!/usr/bin/env python3
"""Generate a full-core Ztt M-destination permutation/state sweep.

This batch covers the 30 remaining int32 M-register operations that do not
need an accumulator: prefix/reduce, row/column broadcast/shift/gather/scatter,
zip/unzip, row/column id, mzero.2d.m, mmov.m.m, mconv.ew and mbcast.m.x.
The program initializes M1/M2 and (for zip) M4/M5, clears M0 before each case,
executes one instruction, observes the result through mmove32.x.m, and checks
an AME_spike-derived 64-bit checksum.
"""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
SCALA = ROOT / "ztt/src/main/scala/ztt/ZttDecode.scala"
JSON_PATH = ROOT / "ztt/data/ztt_v0_6.json"

PREFIX_REDUCE = [
    "mprefixadd.col", "mprefixadd.row", "mprefixmax.col", "mprefixmax.row",
    "mreduceadd.col", "mreduceadd.row", "mreducemax.col", "mreducemax.row",
    "mreducemin.col", "mreducemin.row",
]
ROWCOL_BCAST = ["mrowbcast.ew.x", "mcolbcast.ew.x"]
ROWCOL_SHIFT = ["mrowshift.ew.x", "mcolshift.ew.x"]
ROWCOL_GATHER = ["mrowgather.ew", "mcolgather.ew"]
ROWCOL_SCAT = [
    "mrowscatadd.ew", "mcolscatadd.ew", "mrowscatmax.ew", "mcolscatmax.ew",
]
ZIP_UNZIP = ["mrowzip.ew", "mrowunzip.ew", "mcolzip.ew", "mcolunzip.ew"]
SIMPLE = [
    "mrowid.ew", "mcolid.ew", "mzero.2d.m", "mmov.m.m", "mconv.ew",
    "mbcast.m.x",
]


def parse_bases():
    text = SCALA.read_text()
    out = {}
    pat = re.compile(
        r'Entry\("([^"]+)",\s*\d+,\s*BigInt\("([0-9a-fA-F]+)",\s*16\),\s*'
        r'BigInt\("([0-9a-fA-F]+)",\s*16\)'
    )
    for m in pat.finditer(text):
        out[m.group(1)] = int(m.group(3), 16)
    return out


def parse_fields(entries):
    fields = {}
    for e in entries:
        fmap = {}
        for tok in e["bits"].split():
            m = re.match(r"^([A-Za-z0-9_]+)\[(\d+)(?::(\d+))?\](?:=(.*))?$", tok)
            if not m:
                raise SystemExit(f"cannot parse bit token {tok!r} for {e['name']}")
            name = m.group(1)
            hi = int(m.group(2))
            lo = int(m.group(3)) if m.group(3) else hi
            if m.group(4) is None:
                fmap[name] = (lo, hi)
        fields[e["name"]] = fmap
    return fields


def make_word(bases, fields, name, vals):
    if name not in bases:
        raise SystemExit(f"no base value for {name}")
    fmap = fields[name]
    word = bases[name]
    for field, value in vals.items():
        if field not in fmap:
            raise SystemExit(f"{name} has no field {field}; fields={list(fmap)}")
        lo, hi = fmap[field]
        width = hi - lo + 1
        mask = (1 << width) - 1
        word &= ~(mask << lo)
        word |= (value & mask) << lo
    return word


def case_specs():
    cases = []
    for name in PREFIX_REDUCE:
        cases.append({"name": name, "fields": {"md": 0, "ms1": 1}, "observe": [0]})
    for name in ROWCOL_BCAST:
        # spec: md, rs1 (valid column/row index), ms2
        cases.append({"name": name, "fields": {"md": 0, "ms1": 6, "ms2": 2}, "observe": [0]})
    for name in ROWCOL_SHIFT:
        # spec: md, rs1 (signed shift amount), ms2
        cases.append({"name": name, "fields": {"md": 0, "ms1": 5, "ms2": 2}, "observe": [0]})
    for name in ROWCOL_GATHER:
        cases.append({"name": name, "fields": {"md": 0, "ms1": 1, "ms2": 2}, "observe": [0]})
    for name in ROWCOL_SCAT:
        cases.append({"name": name, "fields": {"md": 0, "ms1": 1, "ms2": 2}, "observe": [0]})
    for name in ZIP_UNZIP:
        # ms1 and ms2 are both sources and destinations; use otherwise-free
        # M4/M5 so the M0/M1/M2 operand patterns are not perturbed.
        cases.append({"name": name, "fields": {"ms1": 4, "ms2": 5}, "observe": [4, 5]})
    for name in ("mrowid.ew", "mcolid.ew", "mzero.2d.m"):
        cases.append({"name": name, "fields": {"md": 0}, "observe": [0]})
    cases.append({"name": "mmov.m.m", "fields": {"md": 0, "ms": 1}, "observe": [0]})
    cases.append({"name": "mconv.ew", "fields": {"md": 0, "ms1": 1}, "observe": [0]})
    # spec: md, rs1 (data), rs2 (source datatype). Use low GPR x4 for the
    # type descriptor so unused M read-address bits stay inside the M file.
    cases.append({"name": "mbcast.m.x", "fields": {"md": 0, "ms1": 5, "ms2": 4}, "observe": [0]})
    seen = set()
    for case in cases:
        if case["name"] in seen:
            raise SystemExit(f"duplicate case {case['name']}")
        seen.add(case["name"])
    return cases


def emit_fill(lines, bases, fields, dst, table, fill_label):
    lines += [
        f"    lla     x14, {table}",
        "    li      x15, 16",
        "    li      x6, 0",
        f"{fill_label}:",
        "    lw      x7, 0(x14)",
        f"    .word   0x{make_word(bases, fields, 'mmove32.m.x', {'md': dst, 'ms1': 7, 'ms2': 6}):08x}",
        "    addi    x14, x14, 4",
        "    addi    x6, x6, 1",
        "    addi    x15, x15, -1",
        f"    bnez    x15, {fill_label}",
    ]


def generate(cases, bases, fields, expected):
    lines = [
        ".option norvc",
        "",
        "/* Generated by gen_ztt_mperm_sweep.py; do not edit by hand. */",
        "/* Cases: 30 integer M-destination prefix/reduce/permute/row-column/    */",
        "/* state/conversion Ztt instructions.  Zip/unzip use M4/M5.             */",
        "/* Self-check: final checksum against an AME_spike-derived constant.    */",
        "/* The sweep_sig store exists so the expected checksum can be recomputed */",
        "/* from an AME_spike --log-commits run of the signature-only variant.    */",
        "/* Move/readback uses v0.6 field[19:15] data/M-source and field[24:20]  */",
        "/* GPR position.  Non-move .x sources use field[19:15] as the scalar.    */",
        ".section .text",
        ".globl _start",
        "_start:",
        "    li      x14, (1 << 25)",
        "    csrs    mstatus, x14",
        "    lla     x14, fail_loop",
        "    csrw    mtvec, x14",
        "    li      x28, 0x48000020          # int32 datatype",
        "    .word   0xa490002b              # ame.acquire",
        "    .word   0xa23e00ab              # msettyp M1, x28",
        "    .word   0xa23e012b              # msettyp M2, x28",
        "    .word   0xa23e022b              # msettyp M4, x28",
        "    .word   0xa23e02ab              # msettyp M5, x28",
        "",
        "    # Fill M1 with 1..16 and M2 with 16..1.",
    ]
    emit_fill(lines, bases, fields, 1, "sweep_table_a", ".Lfill_m1")
    emit_fill(lines, bases, fields, 2, "sweep_table_b", ".Lfill_m2")
    lines += [
        "",
        "    # Fill M4/M5 with a second pattern for row/column zip and unzip.",
    ]
    emit_fill(lines, bases, fields, 4, "sweep_table_c", ".Lfill_m4")
    emit_fill(lines, bases, fields, 5, "sweep_table_d", ".Lfill_m5")
    lines += [
        "",
        "    li      x5, 5                    # scalar shift offset / mbcast data",
        "    li      x6, 1                    # valid broadcast column/row index",
        "    li      x4, 0x48000020           # mbcast source datatype",
        "    li      x8, 0",
        "    li      x9, 5",
        "    li      x10, 10",
        "    li      x11, 15",
        "    li      x12, 0                   # checksum",
        "    li      x16, 0                   # case index",
        "",
    ]
    for i, case in enumerate(cases):
        name = case["name"]
        safe = name.replace(".", "_")
        lines.append(f".Lcase_{i:03d}_{safe}:")
        lines.append("    # " + name)
        lines.append("    .word   0xa23e002b              # msettyp M0, x28 (clear M0)")
        lines.append(f"    .word   0x{make_word(bases, fields, name, case['fields']):08x}")
        for m in case["observe"]:
            for pos_reg in (8, 9, 10, 11):
                obs = make_word(bases, fields, "mmove32.x.m", {"rd": 7, "ms1": m, "ms2": pos_reg})
                lines.append(f"    .word   0x{obs:08x}              # mmove32.x.m x7, M{m}, x{pos_reg}")
                lines.append("    slli    x13, x12, 3")
                lines.append("    xor     x12, x12, x7")
                lines.append("    add     x12, x12, x13")
        lines.append("    xor     x12, x12, x16")
        lines.append("    addi    x16, x16, 1")
    lines += [
        "",
        "    .word   0xa4a0002b              # ame.release",
        "    lla     x14, sweep_sig",
        "    sd      x12, 0(x14)",
    ]
    if expected is None:
        lines += [
            "    lla     x14, tohost",
            "    li      x15, 1",
            "    sd      x15, 0(x14)",
            "    fence   rw, rw",
            "pass_loop:",
            "    j       pass_loop",
        ]
    else:
        lines += [
            f"    li      x14, {expected}          # AME_spike checksum",
            "    bne     x12, x14, fail_loop",
            "    lla     x14, tohost",
            "    li      x15, 1",
            "    sd      x15, 0(x14)",
            "    fence   rw, rw",
            "pass_loop:",
            "    j       pass_loop",
        ]
    lines += [
        "fail_loop:",
        "    j       fail_loop",
        "",
        ".section .tohost,\"aw\",@progbits",
        ".align 6",
        ".globl tohost",
        "tohost: .dword 0",
        ".globl fromhost",
        "fromhost: .dword 0",
        "",
        ".section .data",
        ".align 6",
        "sweep_table_a:",
        "    .word   1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16",
        "sweep_table_b:",
        "    .word   16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1",
        "sweep_table_c:",
        "    .word   257, 258, 259, 260, 261, 262, 263, 264, 265, 266, 267, 268, 269, 270, 271, 272",
        "sweep_table_d:",
        "    .word   272, 271, 270, 269, 268, 267, 266, 265, 264, 263, 262, 261, 260, 259, 258, 257",
        ".align 3",
        "sweep_sig:",
        "    .dword  0",
        "",
    ]
    return "\n".join(lines)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--expected", type=lambda s: int(s, 0), default=None,
                    help="expected 64-bit checksum; omit to emit a signature-only program")
    args = ap.parse_args()
    entries = json.loads(JSON_PATH.read_text())
    bases = parse_bases()
    fields = parse_fields(entries)
    cases = case_specs()
    for case in cases:
        if case["name"] not in bases:
            raise SystemExit(f"missing base for {case['name']}")
    text = generate(cases, bases, fields, args.expected)
    Path(args.out).write_text(text)
    print(f"wrote {args.out}: {len(cases)} cases, checksum={args.expected is not None}")


if __name__ == "__main__":
    main()
