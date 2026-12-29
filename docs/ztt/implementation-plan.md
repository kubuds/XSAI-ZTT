# Ztt v0.6 implementation plan for XiangShan

## Baseline and scope

- Base repository: `OpenXiangShan/XSAI`, branch `master`, commit
  `2e54489dc0b341910d039caff906eec8343fc686` (2026-12-25).  XSAI is the
  OpenXiangShan XiangShan-derived core that already has an AME/CUTE matrix
  path.  Its current matrix ISA is the older XSAI AME proposal 14, so its
  instruction encodings and CSRs must not be mixed with Ztt v0.6.
- Target specification: `riscv/riscv-attached-matrix-extension` v0.6,
  commit `8d27acd`, released 2026-08-16.  v0.6 is still a draft.
- Implementation configuration for the first vertical slice:
  - `N = 4`, `AME_NELEM = 16`, `AME_UNIT_DATATYPE_SIZE = 32`.
  - `AME_NUM_M_REGS = 16`, `AME_NUM_ACC_REGS = 4`.  ZTT v0.6 makes
    `AME_NUM_M_REGS` an implementation parameter whose legal values are 16 and
    32 (`state.adoc` §3.1.1, `parameters.adoc` §4.3); with 16, fields 16-31
    must raise Illegal Instruction.  This first-slice choice of 16 is
    therefore legal and is the value any Difftest reference must match.
    A matching auxiliary reference is built at `~/ame-spike-m16` with
    `kNumMRegisters=16`.
  - Supported datatypes initially: signed/unsigned 32-bit integer and
    FP32.  Unsupported tuples follow the common contract: set
    `amestatus.UN`, leave destinations unchanged, and do not trap.
  - The first slice therefore has no pack/group cases for 8/16/64-bit
    datatypes; those are added after the 32-bit path is complete.
- Source of truth: the v0.6 repository (`src/*.adoc`) and the v0.6 PDF.
  The QEMU v0.6 implementation is used as an independent functional oracle
  when available.

## Why a separate `ztt` subproject first

The existing XSAI matrix path is built around AME proposal-14 tokens,
`mtilem/n/k`, CUTE's fixed tensor shapes, and old encodings.  Reusing
those pieces would make the Ztt v0.6 type-sidecar model and 16 M / 4 Acc
register file ambiguous.  The first commits therefore build and test the
Ztt IP as an isolated Chisel subproject under the same repository.  Once
its architectural state, decoder, execution engine and memory interface
are stable, the block is instantiated in the XiangShan pipeline and the
XSAI regression suite is run.

## Work breakdown

| Phase | Functional increment | Required tests |
|---|---|---|
| P0 | Reconstruct reproducible XSAI baseline and local toolchain | `DecodeUnitTest` and a minimal XSAI smoke test pass |
| P1 | Ztt architectural state, ownership, CSRs, Md/Ad sidecars | directed unit tests for reset, acquire/release, unsupported types, CSR access rules |
| P2 | Instruction decoder for all 138 Ztt encodings | decode-width/field tests generated from the v0.6 instruction table |
| P3 | Resource/datatype/state instructions and 1D integer ALU | state and elementwise tests for supported 32-bit tuples |
| P4 | Memory loads/stores and permutation/zip/gather | memory-model tests, alignment and address tests |
| P5 | 2D matrix multiply and reductions/prefix | golden matrix tests, transposition tests |
| P6 | FP32 arithmetic, conversions, and math approximations | edge-case tests for NaN/Inf/signed zero/rounding; documented ulp bounds |
| P7 | 8/16/64-bit datatypes, packing and wide groups | pack/group formation tests, UN behavior for unsupported tuples |
| P8 | Native XiangShan integration and difftest | Ztt decode/issue/ROB tests plus existing XSAI regression |
| P9 | Performance evaluation | cycle counts for 4x4 and tiled GEMM, scalar baseline comparison |

## Integration design

The intended core path is deliberately narrow:

1. Decode `CUSTOM-1` (`0x2b`) as a Ztt instruction and pass the raw
   32-bit instruction and needed X-register sources to a Ztt functional
   unit.  A catch-all decode entry is enough because the Ztt unit owns the
   full v0.6 field decoder.
2. Serialize Ztt operations until the dependencies on the Ztt register
   file are modeled in the core.  The first prototype uses a blocking
   command slot; a later step replaces it with precise matrix-register
   scoreboarding.
3. Memory instructions use the existing memory subsystem through a
   dedicated Ztt memory port; no address translation or permission checks
   are bypassed.
4. CSRs `0xCC0`-`0xCC5` and `0x800` are integrated into `NewCSR`; MS
   state lives in `mstatus`/`vsstatus` and ownership lives in the Ztt
   unit.

## Test and regression policy

- Every commit must add or extend a directed test and must be green before
  it is committed.
- Unit tests use a small independent model of the affected architectural
  state; full instruction tests use the v0.6 operation text as the oracle.
- After core integration, each commit runs the Ztt tests and the affected
  XSAI decode/issue tests; the broader XSAI regression is run for
  integration commits.
- No result is described as hardware-verified unless it was actually run
  on hardware.  Simulation results are labeled as simulation.

## Commit identity

All commits use:

```
Author: Futaba KUBUDS <futaba@kubuds.cn>
Signed-off-by: Futaba KUBUDS <futaba@kubuds.cn>
```

## Known constraints and open work

- Ztt v0.6 is a draft; a future v0.7 can change encodings and ownership
  rules.  The implementation records the pinned commit.
- The 32-bit-only MVP does not yet cover the packed/wide datatype cases,
  all FP formats, or the complete transcendental math set.
- Full XSAI emulator and Ztt core integration are additional milestones,
  not part of the isolated state-model commit.
