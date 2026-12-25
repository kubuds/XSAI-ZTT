#!/usr/bin/env python3
"""Generate ZttDecode.scala/ZttOp from the official v0.6 instruction table.

Usage:
  python3 scripts/gen_ztt_decode.py data/ztt_v0_6.json > src/main/scala/ztt/ZttDecode.scala
"""
import json, re, sys

z = json.load(open(sys.argv[1]))
pat = re.compile(r'([A-Za-z0-9_.]+)\[(\d+):(\d+)\](?:=0x([0-9a-fA-F]+))?')

def parse(bits):
    mask = val = 0
    for name, hi, lo, v in pat.findall(bits):
        hi, lo = int(hi), int(lo)
        # R1 splits the 10-bit xfunct10 field into its relative [9:5]/[4:0]
        # halves; those map to instruction bits [24:20]/[19:15].
        if name.startswith('xfunct10'):
            hi += 15
            lo += 15
        if v:
            vv = int(v, 16) << lo
            m = ((1 << (hi - lo + 1)) - 1) << lo
            mask |= m
            val |= vv
    return mask, val

def ident(name):
    parts = re.split(r'[._]', name)
    out = parts[0]
    for p in parts[1:]:
        out += p[:1].upper() + p[1:]
    return out

def main():
    print('// Copyright (c) 2026 Futaba KUBUDS')
    print('// Generated from riscv/riscv-attached-matrix-extension v0.6 (8d27acd).')
    print('// Do not edit by hand; regenerate with ztt/scripts/gen_ztt_decode.py.')
    print('package ztt')
    print('import chisel3._')
    print('import chisel3.util._')
    print('object ZttOp {')
    for x in z:
        print(f'  val {ident(x["name"])}: UInt = {x["order"]}.U(8.W)')
    print(f'  val count: Int = {len(z)}')
    print('  val names: Seq[String] = Seq(')
    for x in z:
        print(f'    "{x["name"]}",')
    print('  )')
    print('}')
    print('object ZttDecode {')
    print('  case class Entry(name: String, op: Int, mask: BigInt, value: BigInt, fmt: Int)')
    print('  // fmt: 0 = R3, 1 = R2, 2 = R1')
    print('  val entries: Seq[Entry] = Seq(')
    for x in z:
        m, v = parse(x['bits'])
        fmt = 2 if 'xfunct10' in x['bits'] else (1 if 'xfunct5' in x['bits'] else 0)
        print(f'    Entry("{x["name"]}", {x["order"]}, BigInt("{m:08x}", 16), BigInt("{v:08x}", 16), {fmt}),')
    print('  )')
    print('  val byName: Map[String, Entry] = entries.map(e => e.name -> e).toMap')
    print('}')

if __name__ == '__main__':
    main()
