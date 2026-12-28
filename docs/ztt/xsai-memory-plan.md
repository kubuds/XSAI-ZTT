# XSAI Ztt memory-path integration plan

## Why this is not a small ZttFU change

`XSCore` exposes no generic memory port.  The memory subsystem is `MemBlock`, whose
instruction side is built from specialized, decoupled issue streams:

- `issueLda`, `issueSta`, `issueStd`, `issueHya` and `issueVldu` for scalar,
  atomic and vector loads/stores, and
- `issueMlsu` for the legacy matrix load/store unit, with
  `MemExuInput(isMatrix=true)` / `MemExuOutput(isMatrix=true)`.

The Ztt memory encodings are not legacy `mls` operations.  They use Ztt
ownership/type state and Ztt M/Acc registers, which are private to `ZttCore`
inside `ZttFU`.  A memory operation must therefore be able to read or write that
private Ztt state while it is executing in the memory pipeline.  There is no such
interface today, and adding one requires changes on both sides of the backend /
`MemBlock` boundary.

## Current implementation boundary

- `ZttFU` has a `ZttMem` request interface inside `ZttCore`.
- The production `ZttCfg` leaves `memReqReady` low.
- `FuConfig.zttLocalMem` enables a private `ZttLocalMem` scratch array solely for
  verification tests.  It is not system memory and must not be presented as the
  XSAI memory path.
- `XSAI` decode routes all 138 encodings, including the ten memory encodings, to
  `FuType.ztt`; those memory encodings therefore still need a real memory endpoint.

## Required incremental implementation

1. **Add a Ztt memory-port interface.**  Extend the Ztt FU path (or add a sibling
   Ztt memory FU) with a decoupled request/response port and route it through the
   relevant execute-unit and `Backend` bundles.
2. **Add a memory endpoint.**  The least invasive endpoint is a new
   `MemExuInput(isMatrix=true)` issue stream in `MemBlock` backed by a Ztt memory
   unit.  That unit must reuse the existing TLB/L1D data path and must sequence the
   Ztt load/store layouts (row/column/strided/tiled and whole-register forms).
3. **Share Ztt state.**  The memory unit must access the same M/Acc/Md/Ad,
   ownership, `amestatus.UN` and type state as the arithmetic `ZttFU`.  This can be
   done either by moving the Ztt state to a core-level shared block with explicit
   ports, or by giving the memory unit explicit M read/write and CSR-sideband
   ports to the existing state.  Both options affect the issue/ROB ordering and
   exception path.
4. **Complete issue/ROB semantics.**  Memory instructions need load/store
   address generation, memory ordering, replay, exception propagation and
   writeback semantics in the XSAI pipeline.  The Ztt memory unit must be
   integrated with the memory scheduler and ROB, not merely be a private test
   memory.
5. **Replace verification.  **  Run the same directed Ztt memory tests against the
   new endpoint and remove `zttLocalMem` from any supported configuration.

## Test strategy

- Keep the current `ZttLocalMem` tests as a functional reference, but label them
  verification-only.
- Add a `MemBlock` unit test that drives one Ztt `mss`/`mls` command and checks the
  TLB/L1D interaction and replay behavior.
- Add a `ZttConfig` integration test that exercises a Ztt memory instruction
  through the actual issue/ROB path with a system-memory model.
- Only then update the performance report from FU-boundary numbers to full
  issue/ROB/cache numbers.

## Status

The memory request port is threaded through the XSAI core and a first
MemBlock-side engine is implemented:

- `FuConfig.zttExternalMemPort` adds a `ZttMemPort` to `FuncUnitIO`.
- `ZttFU` drives it from the `ZttMem` request signals.
- `ExeUnitIO`, `ExuBlockIO` and `BackendIO` expose the same port.
- `BackendInlinedImp` chains `intExuBlock.io.zttMem` to `BackendIO`.
- `MemBlock` exposes a `zttMem` port and instantiates `ZttMemEngine`.
- `ZttMemEngine` turns the 32-bit beat protocol into TileLink Get/PutPartial
  requests on the uncached L2 `uncache_xbar`.
- `XSCoreImp` connects `backend.io.zttMem` directly to `memBlock.io.zttMem`.

`ZttMemEngineTest` writes and reads 32-bit words through a `TLRAM` at byte
offsets 0 and 4, checking the TL byte-lane handling, and checks two Ztt engines
sharing a `TLXbar` with overlapping client source ranges.
`ZttMemPathIntegrationTest` runs a ZttFU `mss.1r` store and `mls.1r` load
through the TL engine and a TLRAM, verifying the architectural data path from
the FU to a TL manager.  `ZttExeUnitTlMemTest` repeats the roundtrip through an
ExeUnit, validating the execute-unit memory-port route with the real TL engine.  It uses Verilator because the Treadle run of the
same path is impractically slow.  `ZttExeUnitMemPortTest`
drives a 16-beat `mls.1r` load against a testbench model, and
`ZttBackendElabTest` confirms the port threads through the backend.

Limitations of this first endpoint:

- The engine uses the uncached L2 path.  TLB translation and TLB/TL
  page/access-fault propagation are integrated and the XSAI PMPChecker failure
  response is wired in; end-to-end PMP/PMA verification and explicit replay are
  not.  Ztt ordering is conservatively serialized at decode.  It is not a
  replacement for the scalar L1D/LSU path.
- The full `XSCore`/SoC graph is not elaborated in a unit test; engine and
  backend integration are compile/elaboration tested separately.
- The verification `ZttLocalMem` remains for the existing local-memory tests.

Remaining: move the engine onto the TLB/L1D data path (or add translation and
fault handling in front), complete explicit replay and full issue/ROB exception
semantics, replace the verification scratch memory, and rerun performance on
the real path.  Ztt instructions are now conservatively ordered by decode-level
`waitForward`/`blockBackward` serialization.


## TLB translation port

`ZttMemEngine` now has an optional `enableTranslation` parameter.  When true
it exposes a `TlbRequestIO` and translates each Ztt request (virtual address,
read/write command, 4-byte size) through a stub TLB before issuing the same TL
Get/PutPartial.  `ZttMemEngineTlbTest` maps VA `0x1000` to PA `0x80000000`,
writes through the translated path, reads it back, and checks the produced
command and address.

The port is now connected inside MemBlock to a dedicated Ztt DTLB requestor
allocated when `HasZtt` is set.  The load TLB width, PTW load filter and the
getGpa/PMP requestor offsets were widened for the extra requestor, and the old
stream-prefetch reuse/`require` was removed.  This path is elaborated as part
of the full `XSTop` SoC for both Ztt and no-Ztt configurations.  The engine
reports TLB page/access faults and TL denied/corrupt responses; `ZttMem` aborts
and `ZttFU` sets the corresponding load/store exception.  The XSAI PMPChecker
failure response is wired into the engine; end-to-end PMP/PMA verification,
explicit replay and full functional ROB semantics are not handled yet.  The
first full-core functional int32 memory tests are now recorded in
`docs/ztt/full-core-memory-validation.md`; they confirm the path works, but
also show that the uncached TL store is not coherent with scalar L1D
(`cbo.inval` is needed) and that typed memory is still int32-only.  Ordering is
conservatively enforced by decode-level `waitForward`/`blockBackward`
serialization.  The default `ZttMemEngine()` still uses the physical address
directly, so existing path tests remain unchanged.


The stub-TLB translation path measures 7 cycles for a 4-byte write and 7
cycles for a 4-byte read (request acceptance through completion) in
`ZttMemEngineTlbTest`; the stub responds immediately, so this excludes a real
DTLB, page walk and L2 latency.
