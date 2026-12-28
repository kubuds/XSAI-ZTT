# Ztt v0.6 to XSAI integration notes

## Current state

- Ztt v0.6 is implemented as a standalone Chisel subproject (`ztt/`), wrapped by
  `ZttCore`.
- `ZttCore` exposes separate raw, memory and math instruction interfaces plus
  the architectural command/CSR ports.  The six management encodings can be
  issued on the raw path.
- `ZttIssue` now wraps the core with one valid/ready/done instruction interface
  and routes each instruction to the correct internal path.  This is the
  intended instruction-side boundary for an XSAI functional-unit wrapper.
- A first XSAI-side wrapper exists: `FuType.ztt`, `FuConfig.ZttCfg` and
  `wrapper.ZttFU`.  It wraps `ZttIssue`, carries the raw 32-bit instruction in
  the immediate field and returns a held 64-bit GPR result.  The raw path is
  represented through `SelImm.IMM_ZTT`/`Imm_ZTT`.
- `ZttXSDecoder` now generates a 138-entry XSAI decode table and feeds
  `FuType.ztt`/`IMM_ZTT`; it reserves two integer sources and one integer
  destination for every encoding and sets `noSpec`.  `XSCoreParameters.HasZtt`
  selects this table in place of the legacy matrix table, and `ZttConfig`
  enables it.  `ZttCfg` is added to the BJU3 execute unit when `HasZtt` is set.
- `ZttIntegrationTest` now elaborates both `ZttFU` and `DecodeUnit` under
  `ZttConfig`, confirms the 138-entry table maps every encoding to
  `FuType.ztt`/`IMM_ZTT`, checks that the full raw instruction survives decode,
  checks GPR-write advertisement (only `ame.acquire`, `agettyp`, `mgettyp` and
  `mmove*.x.m`), executes raw `ame.acquire`, `msettyp` and `mgettyp` through
  `ZttFU`, performs a scalar-to-M-to-scalar `mmove32` roundtrip, adds two
  M registers with `madd.ew` before reading the result back to GPR, and checks
  an FP32 `mexp2.ew` result (`2^1 = 2`) through M and GPR.  CSR coverage also
  includes immediate (`csrrwi`), bit-clear (`csrrc`) and read-only
  (`ameown`) illegal-write checks.  A 4x4 int32 `mmulacc.2d`/`mmov.m.a`
  sequence checks the 2D matrix multiply path (all-ones A and B give 4).
- The XSAI integration test suite is green at 82 tests, including an
  all-138-encoding `DecodeUnit` mapping test, an all-42-entry Ztt CSR window
  decode test, a full `Backend` elaboration with `ZttCfg` in BJU3, a BJU3
  `ExeUnit` elaboration, single-FU and Alu/Ztt multi-FU `ExeUnit` functional
  acquire tests, a back-to-back ExeUnit state/roundtrip sequence, an
  `ExeUnit` external-memory-port 1r beat test, a `ZttCfg` uncertain-latency
  config test, a full-Backend elaboration with the memory port threaded through
  ExuBlock/Backend, an `XSCore` DTS-binding
  construction test, a 4x4 2D matrix multiply, row-sum/column-max reductions
  and row-prefix sums through ZttFU, int8-packed to int32 `munpack.ew.x` and
  int32 to packed int8 `mpack.ew.x` tests through ZttFU, an `amestatus.UN`
  mismatch test through ZttFU, an ownership release/reacquire lifecycle test,
  an unsigned 32-bit wraparound arithmetic test, a capability/amexsat CSR
  test, an Acc type set/read test, a dual-write `mcolzip.ew` test, and
  `mss.rm`/`mls.rm`, `mss.1r`/`mls.1r`, `mss.rm`/`mls.cm` and
  `mss.cm`/`mls.rm` local-memory transfers.
- Tests that need a stable `BackendParams` must store one `XSCoreParameters`
  value and return it from the `XSCoreParamsKey` partial.  Building a fresh
  `.copy(...)` on every `p(XSCoreParamsKey)` lookup gives each query its own
  lazy `backendParams`, so the wakeup mutations made by `Backend` are not
  visible to later child modules.

## Standalone full-core elaboration boundary

The full `Backend` can be elaborated in isolation, but `XSCore`, `XSTile` and
`XSTileWrap` cannot be closed standalone with the current test configuration:

- `XSCore` has `HasXSDts`, which calls RocketChip `ResourceBinding` in its
  constructor and therefore needs an enclosing `BindingScope`.  A test wrapper
  that extends `LazyModule with BindingScope` satisfies this; the
  `ZttCoreElabTest` checks that construction and DTS binding work.
- Elaborating `XSCore` alone then fails Diplomacy because
  `memBlock.frontendBridge.instr_uncache_node` needs a manager.  `XSTile`
  connects it to `l2top.i_mmio_port`, so `XSCore` is not a closed graph.
- `XSTile` alone fails on `l2top.tile.clint_int_node`, because `XSTileWrap` /
  the SoC top supplies the CLINT IRQ source.
- A full-core verification therefore requires a closed SoC top-level graph
  (including `XSTileWrap`, interrupt sources and the L2/SoC interconnect), not
  just `XSCore` or `XSTile` in a unit test.
- `ZttConfig` also supplies `DebugOptionsKey`; the execute-unit test checks the
  LogUtils/PerfCounter/Debug configuration keys while elaborating BJU3.
- The legacy XSAI matrix CSRs share the Ztt CSR addresses, so the legacy
  `tlenb`/`trlenb`/`alenb`/`msync`/`mtilem` decode overrides are disabled when
  `HasZtt` is set.
- `ZttCfg` uses uncertain latency because Ztt operations take different numbers
  of cycles, and `FuType.ztt` is classified as an integer FU for pipeline
  bookkeeping.  The uncertain-latency setting is covered by a config test; the
  single-FU ExeUnit tests use Verilator because uncertain latency enables the
  clock gate path.
- `ZttLocalMem` is a verification harness only.  Production `ZttCfg` uses the
  external memory port, threaded through `ExeUnit`, `ExuBlock` and `Backend`
  to `MemBlock`.  `ZttMemEngine` turns each beat into a TileLink
  Get/PutPartial on the uncached L2 xbar; it does not use the XSAI LSU/TLB yet.
  `ZttIntegrationTest` also reports direct `ZttFU` issue latencies for
  management, 2D integer and `mexp2` operations.
- `DecodedInst.imm` is widened to 32 bits so the raw Ztt instruction is not
  truncated before issue; `ZttXSDecoder` now sets `xWen` only for encodings
  that actually write an X register.
- Standard CSR instructions targeting the Ztt CSR window (`0x800`, `0xCC0`-`0xCC5`)
  are now decoded to `FuType.ztt` and executed by `ZttCore`, which uses the
  internal ZttState for read-modify-write semantics.  This is a Ztt-specific
  decode override, not a connection to the XSAI CSR unit.
- `ZttMemEngine` is attached to `MemBlock.uncache_xbar`, and `XSCore` connects
  `backend.io.zttMem` to `memBlock.io.zttMem`.  With translation enabled it
  uses the dedicated DTLB requestor.  TLB page, guest-page and access faults
  plus TL denied/corrupt responses propagate to Ztt load/store exceptions, and
  the XSAI PMPChecker failure outputs are wired into the engine.  Ztt
  instructions are conservatively ordered by decode-level
  `waitForward`/`blockBackward` serialization.  The real `PMPChecker` denial
  path is covered by `ZttPmpCheckerTest`, and `ZttPmpEngineTest` drives the
  engine's PMP-failure input from that real checker; `ZttPmpCsrTest` programs
  and checks the PMP CSRs, and `ZttPmpEngineTest` now programs the CSRs and
  reaches the engine access-fault path.  The 1-core full-core smoke Difftest
  now exercises the real issue queue/ROB commit path; a full-core PMP/TLB/fault
  workload, explicit replay sequences and full instruction coverage remain open.
  `ZttLocalMem` remains only for the verification-only local-memory tests.
- Ztt decode, `ZttFU`, BJU3/ExeUnit, `Backend` and `MemBlock` are integrated.
  A 1-core full-core SoC Verilator build and `ztt-smoke.elf` Difftest run are
  completed; broader full-core workloads are still missing.  Ztt exceptions are
  routed into `ExceptionGen` via a dedicated writeback group, covered by
  `ZttRobExceptionTest`.

## Structural constraint

The current XSAI checkout contains the legacy XSAI AME proposal/matrix path:

- `MatrixDecoder` decodes legacy AME instructions for CUSTOM-1 (opcode 0x2b).
- Legacy state uses `mcfg` and the `AmuCtrlIO`/AMU control flow.
- Legacy FUs are `FuType.mma`, `FuType.marith`, `FuType.mls` and
  `FuType.mrelease`.

Ztt v0.6 also uses CUSTOM-1.  It cannot coexist with the legacy matrix decoder
on the same opcode unless a configuration switch replaces the legacy table or
the legacy extension is disabled.  Simply adding Ztt entries to the existing
`MatrixDecoder` would create overlapping bit patterns.

## Integration options

1. **Replace legacy matrix decode under a configuration switch** (spec-compliant
   Ztt opcode).  Add a Ztt decode table, a Ztt FU type/FU, ownership/type state
   and an LSU adapter; disable the legacy `MatrixDecoder` in that
   configuration.
2. **Expose Ztt as an external accelerator** through an AMU-like control
   stream.  This would not make Ztt instructions first-class pipeline
   instructions and would need a custom operand/state protocol.
3. **Prototype-only distinct opcode**.  Useful for bring-up but not a
   specification-conforming v0.6 implementation.

## Integration status and remaining work

- 138 encodings decode to `FuType.ztt`/`IMM_ZTT`; done.
- `ZttFU` is in BJU3, and ExeUnit/Backend elaboration plus direct ExeUnit
  execution pass; Ztt decode sets `waitForward`/`blockBackward`, but a
  functional issue-queue/ROB run remains.
- Ownership, `Md`/`Ad` and the Ztt CSR window are implemented inside the Ztt
  state/CSR path, not the XSAI CSR unit; privilege/MS behavior and the
  functional ROB exception path remain.
- GPR operand read and `rd` writeback work through `ZttFU`/ExeUnit; Ztt
  exceptions now enter `ExceptionGen`, but full issue/writeback/ROB integration
  remains unverified.
- Memory uses `ZttMemEngine` on the uncached TL path; TLB translation and
  TLB/TL page/access fault propagation are implemented, and the XSAI PMPChecker
  failure response is wired into the engine, while end-to-end PMP/PMA
  verification and explicit replay remain; Ztt ordering is conservatively
  serialized at decode.
- Legacy matrix decode is replaced when `HasZtt` is set; legacy matrix CSRs are
  no longer decoded in Ztt mode.
- Performance is measured at the FU, ExeUnit and TL/TLRAM boundaries; a
  full-core benchmark remains.

## Current regression status

The standalone Ztt regression is green at 62 tests and the XSAI Ztt integration
suite at 82 tests.  The full 16-test `ZttIntegrationTest` class passed in about
55 minutes on the current tree; the remaining integration classes were run
individually.  The root XSAI mill build also exposes a `ztt` module and
nested `ztt.test` target that compile the same sources/tests
(`mill ztt.compile`, `mill ztt.test.testOnly ztt.ZttDecoderTest`).  Decode,
`ZttFU`, ExeUnit, Backend and the MemBlock TL memory path are exercised by the
integration tests.  Full `XSTop` elaboration is covered by `ZttTopElabTest`,
`XSTopNoZttElabTest`, and `ZttDifftestTopElabTest` (which enables Difftest via
`ZttDifftestConfig`); constructing `XSCore` standalone still needs the L2/SoC
managers and interrupt sources, and there is no functional issue/ROB harness
yet.  A local AME_spike v2 ABI adapter is present and its `ref_state_t`/v2
round-trip test passes, but a full-core Spike-vs-RTL run has not been done.

## Ztt memory TLB connection

`ZttMemEngine` has an optional `TlbRequestIO`; MemBlock now allocates a
dedicated DTLB requestor when `HasZtt` is set.  The load TLB width, PTW load
filter and the getGpa/PMP requestor offsets account for the extra requestor.
`ZttConfig` no longer requires the prefetcher to be disabled.  The dedicated
port is connected to `ZttMemEngine`.  The engine turns TLB page, guest-page and
access faults and TL denied/corrupt responses into corresponding outputs; these
are propagated through `ZttIssue`/`ZttFU` to the load/store exception vector.
The XSAI PMPChecker failure response is wired into `ZttMemEngine`; an
end-to-end programmed-PMP test is still not handled.
