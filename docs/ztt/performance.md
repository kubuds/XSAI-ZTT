# Ztt prototype: interim performance characterization

Status: interim.  All 138 v0.6 instruction encodings have an execution path,
and the Ztt FU is wired into XSAI `DecodeUnit`, BJU3 and the elaborated
`Backend`.  The numbers below are still FU/ExeUnit-level measurements; there
is no functional issue-queue/ROB/cache/TLB run or full-core benchmark yet.

## Method

- Chiseltest, N=4, AME_NELEM=16, UDS=32.  `ZttFU` functional tests use the
  default Treadle backend; the BJU3 elaboration test uses Verilator 5.048.
- The prototype memory port is a single-beat, zero-latency request interface.
  A 4x4 int32 square therefore takes 16 data beats, one element per cycle.
- Measured by `ZttPerfTest`: `mls.rm` from the setup edge through the
  completion edge takes 17 cycles: 1 setup cycle plus 16 element beats.
- The 2D multiply instruction is combinational in the current `ZttExec`
  prototype and is modeled as 1 instruction cycle for this interim estimate.
- The XSAI baseline uses the existing integer pipeline. No cache, translation
  or multi-cycle memory effects are included in this table.

## XSAI ZttFU issue latency

Measured from a direct `ZttConfig` `ZttFU` issue to the first completion pulse,
without an issue queue, forwarding network or cache.  These are FU-boundary
numbers, not full-core latencies:

| Operation | Cycles |
|---|---:|
| `ame.acquire` | 3 |
| `msettyp` | 3 |
| `mgettyp` | 3 |
| `mmove32.m.x` | 3 |
| `mmove32.x.m` | 3 |
| `madd.ew` | 3 |
| `mexp2.ew` | 19 |

The 19-cycle `mexp2` is the arithmetic/table sequence in `ZttMath`; the
management and 2D integer operations complete in the wrapper's issue/complete
overhead.

### ExeUnit boundary

`ZttExeUnitExecTest` measures the interval from the ExeUnit acceptance edge to
the first output-valid pulse.  Both a single-FU `ZttCfg` ExeUnit and an
`AluCfg`+`ZttCfg` ExeUnit report 2 cycles after acceptance for `ame.acquire`.
The direct ZttFU measurement counts the acceptance cycle as well, so these two
views describe the same 3-cycle total.  The ExeUnit dispatcher and multi-FU
selection do not add a visible cycle for this case.

A real issue-queue/ROB path, forwarding network, cache and TLB remain
unmeasured.  Reductions and prefix operations run through the same raw ZttExec
path, but were not separately latency-benchmarked.

### ZttFU to TileLink memory path

`ZttMemPathIntegrationTest` runs `mss.1r` and `mls.1r` through `ZttFU`,
`ZttMemEngine` and a `TLRAM` and counts cycles from the issue handshake through
completion.  Both the 16-beat store and the 16-beat load measured 99 cycles.
This includes the TL Get/PutPartial transaction and engine response for every
32-bit beat, but uses a fast local TLRAM as the TL manager.  It excludes TLB
translation, L2, cache allocation, and system-level memory latency, so it is a
lower bound for the physical-address path rather than a full-core memory
latency.

## 4x4 int32 GEMM cycle model

Ztt (2 loads + 1 multiply + Acc-to-M + 1 store):

| Step | Instructions | Data cycles |
|---|---:|---:|
| Load A (mls.rm) | 1 | 16 |
| Load B (mls.rm) | 1 | 16 |
| mmulacc.2d | 1 | 1 |
| mmov.m.a | 1 | 1 |
| Store C (mss.rm) | 1 | 16 |
| **Total** | **5** | **50** |

Scalar RV64GC baseline (no vector extension), counting the same work:

| Operation | Instructions |
|---|---:|
| Load A and B (32 loads) | 32 |
| Multiply (16 outputs x 4) | 64 |
| Add (16 outputs x 3) | 48 |
| Store C (16 stores) | 16 |
| **Total** | **160** |

At 1 instruction per cycle, the scalar baseline is 160 cycles before loop and
address-generation overhead. The Ztt prototype is modeled as 50 cycles
(3.2x fewer cycles) and 5 issued instructions (32x fewer instructions). The
result is dominated by the first single-beat memory prototype and is not a
claim about XSAI's eventual LSU latency.

## Limitations and open work

- The Ztt decode table, ZttFU, BJU3 ExeUnit, full XSAI Backend and a
  MemBlock-side TileLink memory engine are integrated at the RTL/elaboration
  level, but there is no functional issue-queue/ROB execution run yet.  The
  standalone Ztt core and `ZttLocalMem` are still used for verification-only
  local memory tests.
- The TL memory engine has optional TLB translation and TLB/TL page/access
  fault propagation, and the XSAI PMPChecker failure response is wired in; but
  end-to-end PMP/PMA verification, multi-cycle ordering/replay and ROB
  exception support are still open.
- The implemented datatype baseline includes int32, packed int8/int16 for
  mpack/munpack, and FP32 for mfrint, the ldexp/redexp family, reciprocal/
  square-root, log2, exp2, sin/cos and tanh.  FP32 general arithmetic/matrix,
  int64 and general FP32 datatypes for every compute instruction are still
  open.
- The FP32 transcendental paths use 1024-segment lookups with linear
  interpolation; their accuracy is implementation-defined and tested with
  explicit ULP/absolute tolerances.
- Performance numbers are an instruction/beat and FU/ExeUnit latency model,
  not measured on the full XSAI core. A final evaluation needs a real closed
  SoC harness and representative workloads.
- The full Verilator regression currently takes about an hour because of the
  HardFloat units and lookup tables; test splitting or area optimization is
  needed before routine use.


### ZttMemEngine TLB path

`ZttMemEngineTlbTest` instruments one 4-byte write and one 4-byte read through
the engine's `TlbRequestIO` and a TLRAM.  With the stub TLB responding in its
testbench immediately, both operations measured 7 cycles from request
acceptance through memory completion.  The count includes the TLB request and
response handshake and the TileLink transaction; it excludes a real DTLB,
PTW page walk, L2 and PMP/access-fault latency.
