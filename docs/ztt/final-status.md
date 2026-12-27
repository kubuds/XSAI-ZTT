# Ztt v0.6 XSAI implementation: final status

This is a prototype implementation, not a production-complete Ztt core.  The
architecture-level work is done through the XSAI decode/FU/ExeUnit/Backend and
a first TileLink memory endpoint; the remaining work is the virtual-memory and
ROB integration described below.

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
- XSAI Ztt integration suite: 82 tests (run as classes; full 16-test
  `ZttIntegrationTest` passed in about 55 minutes before the later test
  additions).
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
  `csrr x3, ameown` through `difftest_memcpy`/`difftest_exec`, releases
  ownership, restores the saved replay state, and checks that `ameown` becomes
  1 again; all pass.

## Performance evidence

- Direct `ZttFU` issue latency: `ame.acquire`/`msettyp`/`mgettyp`/`mmove`/
  `madd.ew` 3 cycles, `mexp2.ew` 19 cycles.
- ExeUnit acceptance-to-completion for `ame.acquire`: 2 cycles after
  acceptance in both single-FU and Alu/Ztt multi-FU tests.
- ZttFU-to-`TLRAM` 16-beat `mss.1r`/`mls.1r`: 99 cycles each.  This excludes
  TLB, L2, cache and system-memory effects.  Full-core throughput under the
  serializing Ztt dispatch policy has not been measured.

## Remaining/blocking work

- **Virtual memory and ordering.**  `ZttMemEngine` has an optional
  `TlbRequestIO` and a translation state machine; a test maps a virtual address
  through a stub TLB to a physical `TLRAM` address.  MemBlock allocates a
  dedicated Ztt DTLB requestor when `HasZtt` is set and no longer reuses the
  stream-prefetch port; the load TLB, PTW filter and getGpa/PMP requestor
  offsets were widened.  The dedicated path is covered by full `XSTop`
  elaboration with Ztt enabled and disabled, but not by a functional full-core
  memory run.  The engine and ExeUnit now propagate TLB page/guest-page/access
  faults and TL denied/corrupt responses.  The XSAI PMPChecker failure outputs
  are wired into `ZttMemEngine` and its engine-level failure path is tested.
  Ztt misaligned/page/guest-page/access exceptions are declared by `ZttCfg` and
  enter `ExceptionGen` through a dedicated Ztt writeback group; a functional
  issue/ROB run, explicit replay semantics and a full-core PMP test are still
  missing.
- **mstatus.MS enable semantics.**  AME_spike raises an illegal instruction
  when Ztt instructions execute with `mstatus.MS == 0`; the smoke test passes
  only after enabling `mstatus.MS`.  The XSAI decode stage now rejects Ztt when
  the CSR-provided `msIsOff` condition is true, and this is tested.  Updating
  `mstatus.MS` to the clean/dirty states on Ztt state changes is still not
  modeled.
- **Functional pipeline execution.**  There is no functional issue-queue/ROB
  test harness: tests exercise decode, ZttFU, ExeUnit, Backend elaboration and
  the memory path separately.  Ztt exceptions route through ExceptionGen's Ztt
  writeback group and the decode-level ordering flags are tested, but the
  remaining integration still needs the Ztt FU to be driven by the real
  issue/writeback/ROB path.
- **Full-core run.**  `XSCore`/`XSTile` still cannot be elaborated standalone,
  but the closed `XSTop` SoC now elaborates with `ZttConfig` in
  `ZttTopElabTest`.  That is elaboration only, not a functional full-core run.
  A standalone AME_spike simulator and a local base adapter for the XSAI
  `ref_state_t`/`difftest_init_v2` v2 ABI are built (see
  `docs/ztt/amespike-v2-adapter.md`); the ABI round-trip test passes.  The full
  Ztt SoC was lowered to 2248 SystemVerilog files and 7442 Verilator C++ files;
  with `--flatten --no-assert` the generated C++ is about 1.6 GB, but compilation
  reached only 64 object files before being terminated by the environment (the
  local build also lacks sqlite3 headers, so ChiselDB was disabled).  Therefore
  `build/emu`, boot/load, and actual Spike-vs-RTL Difftest execution are still
  missing.  The optional `ref_ame_replay_state_*` interface now saves/restores
  the full Ztt state unit, but an actual XSAI replay run and Sdtrig execution
  are still missing; the v2 adapter preserves trigger CSR state in a shadow for
  ABI sync.
- **Final performance.**  Full issue/ROB/cache/TLB latency has not been
  measured; current numbers are FU/ExeUnit/TL-path estimates.
- **Verification memory.**  `ZttLocalMem` remains a verification-only scratch
  memory behind `FuConfig.zttLocalMem`; it is not system memory.
