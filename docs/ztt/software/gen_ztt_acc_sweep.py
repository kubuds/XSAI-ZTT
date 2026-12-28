#!/usr/bin/env python3
"""Generate a full-core Ztt accumulator/2D/packed move sweep.

The batch covers 11 int32/packed instructions that need accumulator or packed
M-register setup: mmov.a.m, mmov.m.a, mzero.2d.acc, the six 2D matrix-multiply
variants, mpack.ew.x and munpack.ew.x.  Accumulator results are copied to M0
with mmov.m.a and read back through mmove32.x.m; pack/unpack use dedicated
M6/M7 and M8/M9 register pairs.  The expected checksum comes from AME_spike.
"""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
SCALA = ROOT / "ztt/src/main/scala/ztt/ZttDecode.scala"
JSON_PATH = ROOT / "ztt/data/ztt_v0_6.json"

ACC2D = [
    "mmulacc.2d", "mmulaccneg.2d", "mmulatacc.2d",
    "mmulataccneg.2d", "mmulbtacc.2d", "mmulbtaccneg.2d",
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


def emit_fill(lines, bases, fields, dst, table, label):
    lines += [
        f"    lla     x14, {table}",
        "    li      x15, 16",
        "    li      x6, 0",
        f"{label}:",
        "    lw      x7, 0(x14)",
        f"    .word   0x{make_word(bases, fields, 'mmove32.m.x', {'md': dst, 'ms1': 7, 'ms2': 6}):08x}",
        "    addi    x14, x14, 4",
        "    addi    x6, x6, 1",
        "    addi    x15, x15, -1",
        f"    bnez    x15, {label}",
    ]


def build_cases(bases, fields):
    def mset_m0():
        return (make_word(bases, fields, "msettyp", {"md": 0, "rs1": 28}),
                "msettyp M0, x28 (int32)")

    def clear_acc():
        return (make_word(bases, fields, "mzero.2d.acc", {"acc": 0}),
                "mzero.2d.acc Acc0")

    def seed_acc_from_m3():
        return (make_word(bases, fields, "mmov.a.m", {"ms": 3, "acc": 0}),
                "mmov.a.m Acc0, M3 (seed)")

    def copy_acc_to_m0():
        return (make_word(bases, fields, "mmov.m.a", {"acc": 0, "md": 0}),
                "mmov.m.a M0, Acc0")

    def acc_case(name, test_fields, observe, post_copy=True, seed=True):
        pre = [mset_m0(), clear_acc()]
        if seed:
            pre.append(seed_acc_from_m3())
        post = [copy_acc_to_m0()] if post_copy else []
        return {
            "name": name,
            "pre": pre,
            "test": {"name": name, "fields": test_fields},
            "post": post,
            "observe": [(observe, (0, 4, 5, 15))],
        }

    cases = [
        # M1 -> Acc0, then read Acc0 back through M0.
        acc_case("mmov.a.m", {"ms": 1, "acc": 0}, 0, seed=False),
        # Seed Acc0 from M3, then copy Acc0 to M0.
        acc_case("mmov.m.a", {"acc": 0, "md": 0}, 0, post_copy=False),
        # Seed Acc0, clear it, then read it back through M0.
        acc_case("mzero.2d.acc", {"acc": 0}, 0),
    ]
    for name in ACC2D:
        cases.append(acc_case(name, {"acc": 0, "ms1": 1, "ms2": 2}, 0))
    # mpack: old packed M6 words, int32 source M7, slot index x6=1.
    cases.append({
        "name": "mpack.ew.x",
        "pre": [],
        "test": {"name": "mpack.ew.x", "fields": {"md": 6, "ms1": 6, "ms2": 7}},
        "post": [],
        "observe": [(6, (0, 4, 5, 15))],
    })
    # munpack: packed int8 source M9, int32 destination M8, slot index x6=1.
    cases.append({
        "name": "munpack.ew.x",
        "pre": [],
        "test": {"name": "munpack.ew.x", "fields": {"md": 8, "ms1": 6, "ms2": 9}},
        "post": [],
        "observe": [(8, (0, 4, 5, 15))],
    })
    seen = set()
    for c in cases:
        if c["name"] in seen:
            raise SystemExit(f"duplicate case {c['name']}")
        seen.add(c["name"])
    return cases


def generate(cases, bases, fields, expected):
    lines = [
        ".option norvc",
        "",
        "/* Generated by gen_ztt_acc_sweep.py; do not edit by hand. */",
        "/* Cases: 11 accumulator/2D/packed-move Ztt instructions.               */",
        "/* Self-check: final checksum against an AME_spike-derived constant.    */",
        "/* The sweep_sig store exists so the expected checksum can be recomputed */",
        "/* from AME_spike --log-commits.                                        */",
        ".section .text",
        ".globl _start",
        "_start:",
        "    li      x14, (1 << 25)",
        "    csrs    mstatus, x14",
        "    lla     x14, fail_loop",
        "    csrw    mtvec, x14",
        "    li      x28, 0x48000020          # int32 datatype",
        "    li      x29, 0x48000008          # int8 packed datatype",
        "    .word   0xa490002b              # ame.acquire",
        "    .word   0xa21e002b              # asettyp Acc0, x28",
    ]
    # int32 register types and initial data
    for m in (0, 1, 2, 3, 7, 8):
        lines.append(f"    .word   0x{make_word(bases, fields, 'msettyp', {'md': m, 'rs1': 28}):08x}              # msettyp M{m}, x28")
    # packed register types (M6 destination, M9 source)
    for m in (6, 9):
        lines.append(f"    .word   0x{make_word(bases, fields, 'msettyp', {'md': m, 'rs1': 29}):08x}              # msettyp M{m}, x29")
    lines += [
        "",
        "    # M1=1..16, M2=16..1, M3=32..47, M7=1..16 (mpack source).",
    ]
    emit_fill(lines, bases, fields, 1, "sweep_table_a", ".Lfill_m1")
    emit_fill(lines, bases, fields, 2, "sweep_table_b", ".Lfill_m2")
    emit_fill(lines, bases, fields, 3, "sweep_table_c", ".Lfill_m3")
    emit_fill(lines, bases, fields, 7, "sweep_table_a", ".Lfill_m7")
    lines += [
        "",
        "    # M6 old packed pattern (slot 1 will be replaced by mpack).",
    ]
    emit_fill(lines, bases, fields, 6, "sweep_table_pack_old", ".Lfill_m6")
    lines += [
        "",
        "    # M9 packed source: slot 1 bytes 0x80..0x8f for munpack.",
    ]
    emit_fill(lines, bases, fields, 9, "sweep_table_pack_src", ".Lfill_m9")
    lines += [
        "",
        "    li      x6, 1                    # pack/unpack slot index",
        "    li      x8, 0",
        "    li      x9, 4",
        "    li      x10, 5",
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
        for word, comment in case["pre"]:
            lines.append(f"    .word   0x{word:08x}              # {comment}")
        test = case["test"]
        lines.append(f"    .word   0x{make_word(bases, fields, test['name'], test['fields']):08x}")
        for word, comment in case["post"]:
            lines.append(f"    .word   0x{word:08x}              # {comment}")
        for m, positions in case["observe"]:
            for gpr, pos in zip((8, 9, 10, 11), positions):
                obs = make_word(bases, fields, "mmove32.x.m", {"rd": 7, "ms1": m, "ms2": gpr})
                lines.append(f"    .word   0x{obs:08x}              # mmove32.x.m x7, M{m}, x{gpr}")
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
        "    .word   32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 46, 47",
        "sweep_table_pack_old:",
        "    .word   0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa",
        "    .word   0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa, 0xaaaaaaaa",
        "sweep_table_pack_src:",
        "    .word   0, 0, 0, 0, 0x83828180, 0x87868584, 0x8b8a8988, 0x8f8e8d8c",
        "    .word   0, 0, 0, 0, 0, 0, 0, 0",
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
    cases = build_cases(bases, fields)
    text = generate(cases, bases, fields, args.expected)
    Path(args.out).write_text(text)
    print(f"wrote {args.out}: {len(cases)} cases, checksum={args.expected is not None}")


if __name__ == "__main__":
    main()
