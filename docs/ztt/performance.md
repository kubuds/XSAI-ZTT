# Ztt prototype: interim performance characterization

Status: interim, measured on the standalone Ztt RTL prototype, not on a
complete XSAI pipeline.  All 138 v0.6 instruction encodings now have an
execution path in the prototype; native XSAI issue/ROB/LSU integration remains
the main open item, so the cycle numbers below are still IP-level estimates.

## Method

- Chiseltest with Verilator 5.048, N=4, AME_NELEM=16, UDS=32, 32-bit datatypes.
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
overhead.  A real issue-queue/ROB path and cache/TLB effects remain unmeasured.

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

- No native XSAI decode/issue/ROB integration; the core is still a standalone
  Ztt RTL subproject plus a wrapper.
- Memory has no translation, protection, access-fault, multi-cycle response or
  ordering support.
- The implemented datatype baseline includes int32, packed int8/int16 for
  mpack/munpack, and FP32 for mfrint, the ldexp/redexp family, reciprocal/
  square-root, log2, exp2, sin/cos and tanh.  FP32 general arithmetic/matrix,
  int64 and general FP32 datatypes for every compute instruction are still
  open.
- The FP32 transcendental paths use 1024-segment lookups with linear
  interpolation; their accuracy is implementation-defined and tested with
  explicit ULP/absolute tolerances.
- Performance numbers are an instruction/beat model, not measured on the full
  XSAI core. A final evaluation needs a real XSAI harness and representative
  workloads.
- The full Verilator regression currently takes about an hour because of the
  HardFloat units and lookup tables; test splitting or area optimization is
  needed before routine use.
