# Ztt v0.6 XSAI implementation: final status

Date: 2026-12-28

This is a prototype implementation, not a production-complete Ztt core.  The
architecture-level work is done through the XSAI decode/FU/ExeUnit/Backend and
the TileLink memory endpoint.  The full `ZttDifftestConfig` Verilator emulator
has now been built and has run a Ztt smoke ELF through the real issue/ROB path
with Spike-vs-RTL Difftest enabled.  Remaining limits are listed at the end.

## Implemented and verified

- 138/138 v0.6 encodings are present in `ZttDecode` and mapped through the XSAI
  `DecodeUnit` to `FuType.ztt`/`IMM_ZTT`.  Ztt instructions are decoded with
  `waitForward` and `blockBackward`, so they dispatch only when the ROB is empty
  and block younger dispatch until retirement.  This conservatively serializes
  Ztt ordering and avoids speculative Ztt-state rollback, at a throughput cost.
  Rename preserves both flags for Ztt CSR-read-shaped instructions instead of
  clearing them through the generic read-only-CSRR optimization.
- `ZttFU` wraps the `ZttIssue`/`ZttCore` implementation and is installed in BJU3
  when `HasZtt` is set.  The full XSAI Backend elaborates with this FU.
- Ownership, descriptors, `amestatus.UN`, the seven Ztt CSRs, capability CSR
  read-only behavior, and the Ztt CSR read-modify-write path are implemented.
- `mstatus.MS` is modeled with an exact read-only classification for Ztt
  instructions.  State-writing instructions mark MS Dirty; `ame.acquire` when
  a new owner is installed and `ame.release` when ownership is released drive
  the Ztt-state `msInit` action through the ZttFU, ExeUnit writeback, ROB
  commit payload and CSR module to set MS Initial.  The real issue/ROB path for
  this transition is exercised by the full-core smoke test below.
- The Ztt memory path is wired from ZttFU through `FuncUnitIO`, `ExeUnitIO`,
  `ExuBlockIO` and `BackendIO` into `MemBlock`.  `ZttMemEngine` converts each
  32-bit beat into TileLink Get/PutPartial on the uncached L2 xbar and is
  tested against a `TLRAM` and a `TLXbar`.
- The integration tests cover decode, CSR, ownership, type, packed conversion,
  2D matrix multiply, reduction/prefix, gather/scatter/zip, compare, bitwise,
  FP32 math, broadcast/conversion/zero, all five memory layouts, misaligned
  Ztt load/store exception propagation, ExeUnit execution, ZttFU-to-TLRAM and
  ExeUnit-to-TLRAM roundtrips.

## Test evidence

- Standalone Ztt suite: 62/62 in the last full run.  At the current tree,
  targeted standalone regressions `ZttIssueTest`, `ZttMemTest`,
  `ZttCoreMemTest` and `ZttCoreTest` were rerun and passed.
- XSAI Ztt integration suite: 83 tests (the previous 82 plus the new
  `ZttStateDirtyTest`).  The full 16-test `ZttIntegrationTest` passed in about
  55 minutes on the earlier commit; targeted current-tree runs
  `ZttStateDirtyTest`, `ZttMstatusDirtyTest`, `XSTopNoZttElabTest` and
  `ZttRobExceptionTest` pass.
- `ZttStateDirtyTest` checks that the exact read-only operations
  (`ame.acquire`, `ame.release`, `agettyp`, `mgettyp`, `mss.1r` and the
  `mmove*.x.m` forms) are classified as not modifying Ztt state, while a
  representative modifying instruction is classified as modifying.
- `ZttIndexBoundaryIntegrationTest` checks at ZttFU level that M16 and Acc4
  management accesses raise illegal instruction in the 16-M/4-Acc baseline.
  The legal M15/Acc3 boundaries and Acc4 out-of-range case are also covered
  by the full-core exception test; M16 full-core comparison remains blocked by
  the 32-M reference configuration.
- Full-core Verilator build: `ZttDifftestConfig`, 1 core,
  `WITH_CHISELDB=0`, 1.4 GiB `SimTop.fir`, 2181 SystemVerilog files, 7827
  Verilator C++ files, and a 143 MiB `build/verilator-compile/emu`.  The final
  build generated the C++ model with `-O0` and compiled it with `-O2`.
- Full-core Spike-vs-RTL Difftest smoke: `build/ztt-smoke.elf` (the
  `ame.acquire`, `msettyp`, `ame.release` sequence) ran with
  `-C 5000 -b 0 -e 0` and exited with code 0.  Difftest enabled after the first
  commit; no register/CSR/state mismatch was reported.  At the cycle limit the
  run was at `pc = 0x80000030` with `instrCnt = 620`, `cycleCnt = 5000`, and
  host time 51.1 s.  This exercises the real issue queue, writeback and ROB
  commit path, including the MS Dirty/Initial transition.
- Full-core int32 Ztt memory/GEMM follow-up: `ztt-mem-load-i32.elf`,
  `ztt-mem-roundtrip-i32.elf`, `ztt-mem-store-i32-cbo.elf` and the
  one/four-iteration `ztt-gemm-i32-{one,four}.elf` pass with Difftest on the
  real issue/ROB path.  The CBO test needs `cbo.inval` because the current uncached
  Ztt store path is not coherent with scalar L1D; the no-CBO control and all
  results are in `docs/ztt/full-core-memory-validation.md`.
- Full-core integer instruction sweeps and debug-move field fix:
  `ztt-sweep-int1d.elf` covers 51 integer 1D arithmetic/bitwise/compare
  encodings, `ztt-sweep-mperm.elf` covers 30 int32 M-destination
  prefix/reduce/permute/row-column/state/conversion instructions with
  AME_spike-derived checksums, and `ztt-move-fields.elf` covers all eight
  `mmove{8,16,32,64}.{m.x,x.m}` encodings.  All pass Difftest on the rebuilt
  model.  The first sweep exposed and fixed a `mmove*.m.x`/`mmove*.x.m` GPR
  source-field ordering bug in `DecodeUnit` and `ZttExec`; it also now sets
  CSR `amestype=int32` so the `.ew.x` scalar cases exercise supported rather
  than unsupported type tuples.  The new decode/exec tests and the existing
  int32 memory/GEMM full-core regressions pass.  Details are in
  `docs/ztt/full-core-instruction-sweep.md`.
- Full-core accumulator/2D/packed-move sweep: `ztt-sweep-acc.elf` covers the
  three A/M/Acc moves and zeroing, six 2D matrix-multiply variants and
  `mpack`/`munpack`, using dedicated packed M6/M9 registers and Acc0 seeds.
  It passes Difftest at `-C 20000` with checksum `0xcc6ed6d889d4c035`; this
  raises the instruction-level readback coverage to 100/138.
- Full-core FP32 frint/scale sweep: `ztt-sweep-fpscale.elf` covers the four
  `mfrint*` modes and the six `mldexp*`/`mrdexp*` exponent-scale forms with
  exact standard FP32 inputs.  It passes Difftest at `-C 15000` with checksum
  `0xbc78cf1704018f01`; readback coverage is now 110/138.
- Full-core FP32 trans/derived sweep: `ztt-sweep-fpmath.elf` covers the eight
  unary math instructions and four log2-derived forms with exact special-point
  inputs.  It passes Difftest at `-C 40000` with checksum
  `0x0da335032b302680`, bringing readback coverage to 122/138.  The test
  deliberately uses bit-exact special values; wide-range approximation
  accuracy remains covered by tolerant unit tests rather than Difftest.
- Full-core management/ownership state test: `ztt-mgmt-state.elf` covers all
  six management instructions (acquire/release, get/set M and Acc datatypes),
  capability/ownership/type CSRs, invalid-descriptor acquire, already-owned
  acquire, and release/re-acquire reset.  It passes Difftest at `-C 8000`
  (self-checking branches, no checksum).  The test exposed and fixed a bug
  where Ztt CSR reads incorrectly marked `mstatus.MS` dirty; the fix also
  aligns CSR write detection with rs1/zimm field semantics.  After rebuilding,
  the new test and all previous full-core tests pass; that batch brought
  readback coverage to 128/138.
- Full-core memory-layout sweep: `ztt-mem-layouts.elf` covers the five loads
  (`mls.1r/rm/cm/st/tst`) and five stores (`mss.1r/rm/cm/st/tst`) with row,
  column, 32-byte strided and transposed-strided layouts.  It checks all 16 M
  elements and, after `cbo.inval`, all expected scalar memory words including
  strided gap sentinels.  It passes Difftest at `-C 40000` with self-checking
  branches (no checksum).  All 138 Ztt instruction encodings now have at least
  one valid full-core readback/self-check case.
- Full-core exception/boundary state test: `ztt-exceptions.elf` uses a
  `mcause`/`mepc`-checking trap handler for ten expected illegal traps
  (unowned Ztt operation, unowned state-CSR read, MS-off capability-CSR read,
  read-only CSRRW, CSRRS/CSRRC with a non-zero rs1 field, CSRRWI/CSRRSI/
  CSRRCI write forms, and Acc4 out of range), plus legal M15/Acc3 boundaries
  and an unsupported-tuple UN check.
  It passes Difftest at `-C 12000` (self-checking branches, no checksum).  It
  found and fixed `mtval=0` for illegal instructions reported by an execution
  unit: NewCSR now falls back to the ROB trap instruction when
  `TrapInstMod` does not have one.  All 16 full-core tests pass after this
  fix.  Misaligned Ztt traps, M-index out-of-range and clearing `mstatus.MS`
  while owned remain open, as detailed below.
- XSAI `ZttTFU` memory path test: `mss.1r` and `mls.1r` roundtrip through
  `ZttMemEngine` and, separately, through ExeUnit, to a `TLRAM`.
- `ZttBackendElabTest` elaborates the complete XSAI Backend with `ZttCfg`.
- `ZttCoreElabTest` constructs `XSCore` DTS bindings inside a `BindingScope`.
- `ZttTopElabTest` elaborates the full `XSTop` SoC with `ZttConfig` (CHIRRTL
  target), including `MemBlock` and the dedicated Ztt DTLB connection.
- `ZttMemEngineTlbTest` checks translated read/write plus TLB page, access and
  guest-page fault outputs and an injected PMP failure; `ZttExeUnitMemPortTest`
  checks that load page/guest-page/access and store page/guest-page/access
  faults reach the ExeUnit exception vector.
- `ZttTlDeniedTest` attaches a `TLError` responder to `ZttMemEngine` and checks
  that a TileLink denied response becomes a Ztt access fault.
- `ZttPmpCheckerTest` exercises a real `PMPChecker` locked M-mode
  no-permission entry; `ZttPmpCsrTest` programs `pmpcfg0`/`pmpaddr0` through
  the distributed CSR interface before checking the denial; and
  `ZttPmpEngineTest` programs the PMP CSRs and drives the engine's PMP-failure
  path from that real checker.
- `XSTopNoZttElabTest` elaborates the full `XSTop` with `HasZtt` disabled to
  guard the non-Ztt DTLB width changes.
- `ZttRobExceptionTest` drives `ExceptionGen` with a Ztt page-fault writeback
  and checks that the exception reaches its output.
- `ZttDifftestTopElabTest` elaborates the full `XSTop` with
  `ZttDifftestConfig` and Difftest interfaces enabled.
- The AME_spike v2 ABI test (`docs/ztt/software/ame-spike-v2-abi-test.cpp`)
  loads the adapter library, calls `difftest_init_v2(1400)`, round-trips
  GPR/FPR/VRF/PC/CSR/FCSR and trigger state, checks the optional AME replay
  state save/restore round-trip, executes `ame.acquire` plus
  `csrr x3, ameown` through `difftest_memcpy`/`difftest_exec` with FS/VS
  disabled in the initial state, releases ownership, restores the saved replay
  state, and checks that `ameown` becomes 1 again; all pass.

## Performance evidence

- Direct `ZttFU` issue latency: `ame.acquire`/`msettyp`/`mgettyp`/`mmove`/
  `madd.ew` 3 cycles, `mexp2.ew` 19 cycles.
- ExeUnit acceptance-to-completion for `ame.acquire`: 2 cycles after
  acceptance in both single-FU and Alu/Ztt multi-FU tests.
- ZttFU-to-`TLRAM` 16-beat `mss.1r`/`mls.1r`: 99 cycles each.  This excludes
  TLB, L2, cache and system-memory effects.
- The full-core smoke run took about 51 seconds of host time for 5000 simulated
  cycles, but it is a correctness smoke under the conservative serializing
  policy, not a performance benchmark.  The single-thread Verilator model runs
  at about 100 cycles/s across the measured tests.
- Full-core 16-iteration int32 GEMM: `ztt-gemm-i32-inline.elf` passes at
  `-C 180000`, pc `0x800000d8` (`pass_loop`), `instrCnt=58737`, IPC 0.326317,
  host 1809.8 s (about 30.2 minutes).  1/4/16-iteration host times and resource
  analysis are in [full-core-performance.md](full-core-performance.md).

## Remaining work and limits

- **Full-core workload coverage.**  The full-core runs now cover the
  acquire/msettyp/release smoke, int32 Ztt load/store, one-, four- and
  sixteen-iteration int32 4x4 GEMMs, the 51-case integer 1D sweep, the 30-case
  M-destination sweep, the 11-case Acc/2D/packed sweep, the 10-case FP32
  frint/scale sweep, the 12-case FP32 trans/derived sweep, the 6-case
  management/ownership state test, the 10-case memory-layout sweep, the
  exception/boundary test and all eight debug-move encodings.  All 138
  encodings now have at least one valid full-core case, but there is no single
  long workload containing all 138 instructions, exception coverage is partial
  (see the gaps below), and FP32 GEMM, a kernel, OpenBLAS/llama.cpp and
  multi-core workloads have not been run.
- **DTLB/PMP/exception end-to-end coverage.**  The dedicated Ztt DTLB
  requestor, PMP requestor, TL denied/corrupt handling and Ztt exception vector
  are implemented and covered at module/engine/ExeUnit/elaboration level.
  Basic full-core int32 Ztt load/store now exercises the dedicated DTLB and TL
  path; a full-core PMP/fault workload is still missing.  Ztt misaligned
  load/store traps are covered at module level only: the full-core Ztt FU
  exception path does not supply the effective address to `mtval`.
- **Reference configuration mismatch.**  ZTT v0.6 defines `AME_NUM_M_REGS`
  as an implementation parameter with legal values 16 and 32
  (`state.adoc` §3.1.1; `parameters.adoc` §4.3).  With 16, register-specifier
  fields 16-31 must raise Illegal Instruction; the two configurations are not
  binary compatible.  XSAI's implementation plan and `ZttParams.numM` choose
  16, which conforms to the draft; the deployed AME_spike reference uses 32.
  This is a reference configuration mismatch, not an XSAI specification
  violation.  A full-core comparison of M16-M31 therefore needs an auxiliary
  reference rebuilt with `kNumMRegisters=16`; the exception test uses the
  compatible Acc4 out-of-range and M15/Acc3 legal boundaries, while
  `ZttIndexBoundaryIntegrationTest` covers XSAI's M16/Acc4 illegal-index
  behavior at FU level.  Changing XSAI to 32 would be a separate
  implementation-parameter decision.  The reference also supports a wider
  datatype set (for example int64), so unsupported-tuple tests use a mixed
  int32/fp32 tuple unsupported by both.
- **Owned clear-MS transition.**  The reference traps a CSR write that clears
  `mstatus.MS` while AME ownership is held.  XSAI's ownership currently lives
  only inside ZttCore and is not visible to the CSR/mstatus write-permission
  path, so this legality rule is not implemented or covered by a passing
  full-core test.
- **Ztt memory coherence with L1D.**  The current uncached TL path can store
  data that a Ztt load sees while a warmed scalar L1D line still returns the old
  value; the new tests use `cbo.inval` after a scalar preload.  Moving the
  engine onto the L1D/LSU coherent path is still open.
- **FP32 typed memory and arithmetic.**  `ZttMem` accepts only int32 typed
  memory and the XSAI ZttExec 2D/most 1D paths tested so far are int32.  FP32
  sgemm and the QEMU AME OpenBLAS/llama results therefore do not yet run as
  XSAI full-core workloads.
- **Full-core build and simulation speed.**  An `-O2`-compiled generated
  `VSimTop_MEFreeList__0.cpp` falsely asserts on high-register writes; the
  emulator used for these runs compiles that one object at `-O1`
  (`ztt-high-read.S` is the control).  At about 100 cycles/s, the 16-iteration
  int32 GEMM now passes on full-core (about 30.2 minutes); kernels,
  OpenBLAS/llama.cpp and multi-core workloads remain out of reach without an
  FPGA/hardware emulator or a much faster simulation model, as detailed in
  [full-core-performance.md](full-core-performance.md).
- **Reference state completeness.**  AME_spike's Ztt M/Acc register file,
  datatype and ownership state are not part of the 1400-byte standard
  `ref_state_t`.  The optional `ref_ame_replay_state_*` interface saves and
  restores the complete Ztt state unit (`sizeof(ztt_unit_t) = 3232`), but it has
  not been exercised in a real XSAI full-core replay flow.
- **Sdtrig.**  AME_spike does not execute Sdtrig triggers.  The v2 adapter
  preserves `tselect`/`tdata1`/`tinfo` in a shadow for ABI round-trip only.
- **Exit and exception behavior.**  The smoke and regression tests end at the
  `-C` cycle limit; `tohost` host-exit semantics are still unverified.
  Full-core exception handling is now exercised by `ztt-exceptions.elf` (ten
  illegal traps plus UN/legal boundaries); the misaligned and owned clear-MS
  exception gaps remain as listed above.
- **Replay and ordering.**  The current design serializes Ztt dispatch and
  avoids speculative Ztt-state rollback.  Explicit replay sequences and the
  throughput cost of this policy are not yet measured in a full workload.
- **Final performance.**  Full issue/ROB/cache/TLB latency has not been
  measured; current numbers are FU/ExeUnit/TL-path estimates.
- **Verification memory.**  `ZttLocalMem` remains a verification-only scratch
  memory behind `FuConfig.zttLocalMem`; it is not system memory.
