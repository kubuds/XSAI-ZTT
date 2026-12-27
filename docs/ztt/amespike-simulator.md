# AME_spike simulator availability

## Source and build

The AME Ztt v0.6 reference simulator was fetched from
`https://github.com/OpenXiangShan/AME_spike`, branch `ztt-v0.6-dev`, commit
`981164a8142d43d4562dc41beafa622ad504bc59`.  It was built and installed in
this workspace:

- source: `xiangshan-ame/sources/AME_spike`
- executable: `xiangshan-ame/tools/amespike-install/bin/spike`
- shared objects and headers: under `xiangshan-ame/tools/amespike-install`

The build required two externally supplied pieces:

- Boost development headers/libraries.  The system had no Boost headers, so
  `libboost1.83-dev`, `libboost-regex1.83-dev` and
  `libboost-system1.83-dev` (plus the small runtime packages) were extracted
  under `xiangshan-ame/tools/boost-prefix`; `configure` was passed
  `--with-boost` and `--with-boost-libdir`.
- The pinned `core-math` submodule at commit
  `708e86ef634414431070336099bb5745f061dc21`.  Only the 20 core-math source
  files included by the Ztt math bridges were fetched, under
  `AME_spike/core-math`.  The rest of the core-math submodule is not needed to
  build the simulator.

Build and checks:

```sh
cd AME_spike
mkdir build && cd build
../configure --with-boost=$BOOST/usr --with-boost-libdir=$BOOST/usr/lib/x86_64-linux-gnu \
  CPPFLAGS="-I$BOOST/usr/include" \
  LDFLAGS="-L$BOOST/usr/lib/x86_64-linux-gnu -Wl,-rpath,$BOOST/usr/lib/x86_64-linux-gnu"
make -j8
make check
```

`make check` completed with exit status 0.  The run built and executed 11 Ztt
unit-test binaries, including `ztt_encoding`, `ztt_decode`, `ztt_semantics`,
`ztt_validation`, `ztt_atomicity`, `ztt_execute`, `ztt_state`,
`ztt_issue_regression`, `ztt_reference`, `ztt_fp_semantics` and
`check-opcode-overlap`.

## Minimal Ztt smoke test

`amespike-smoke.S` and `amespike-smoke.ld` in this directory assemble a
minimal RV64 ELF that:

1. writes `mstatus.MS` (bits 25:24) to enable the Ztt/AME state;
2. executes `ame.acquire`, `msettyp` (int32) and `ame.release`;
3. exits through the Spike HTIF `tohost` symbol.

The program was assembled with the extracted GNU RISC-V binutils and run as:

```sh
spike --isa=rv64imafdc_ztt \
  --log=ztt-smoke.log \
  amespike-smoke.elf
```

It completed with exit status 0 and the log showed the three Ztt instructions
retiring, with no illegal-instruction trap.  This is evidence that AME_spike
decodes and executes the v0.6 Ztt instructions for this sequence.

## Important architectural condition discovered

When `mstatus.MS` is not enabled, AME_spike raises `trap_illegal_instruction`
on `ame.acquire`.  The smoke program passes only after setting `mstatus.MS`.
The XSAI decode stage now rejects Ztt instructions through the CSR-provided
`msIsOff` signal (tested in `ZttDecodeAllTest`).  A conservative dirty path for
`mstatus.MS` is also enabled: the ROB `dirtyMs` field exists under `HasZtt`, and
`MstatusModule` marks `mstatus.MS` Dirty when a `FuType.ztt` instruction
commits.  `ZttMstatusDirtyTest` checks the Initial-to-Dirty transition at the
`MstatusModule` level; the full ROB commit path has still only been elaborated.

## Remaining full-core simulator blocker

AME_spike is a standalone ISA simulator.  Its `libriscv.so` is **not** an
XiangShan DiffTest reference shared library:

- AME_spike does not contain the `difftest` adapter directory;
- the DiffTest adapter from `OpenXiangShan/riscv-isa-sim` failed to compile
  against AME_spike because AME_spike lacks the adapter's XiangShan-specific
  `state_t`/`sim_t`/`processor_t`/`cfg_t` APIs (for example `mscratch`,
  `nonvirtual_satp`, public `sim_t::step`, `set_mmio`, `dut_store_commit`,
  `enable_difftest_logs` and `cfg_t::force_override`);
- the current XSAI difftest `refproxy` uses the newer `ref_state_t` /
  `difftest_init_v2` ABI, whereas the available reference adapter is the older
  `diff_context_t` wrapper.

A compatible AME DiffTest adapter (or an AME_spike branch with that adapter)
is still needed before `riscv64-spike-so` can replace the 0-byte placeholder
and before a full-core Spike-vs-RTL difftest run is possible.

## Legacy DiffTest adapter experiment

As a next step, the `difftest` adapter from `OpenXiangShan/riscv-isa-sim` was
copied into AME_spike and the missing XiangShan-specific APIs were added
locally (state aliases for `mscratch`/`sscratch`/`nonvirtual_satp`, public
`sim_t::step`/`addr_to_mem`, `set_mmio`, `dut_store_commit`,
`enable_difftest_logs`, `sc_failed`, `in_ambiguation_state`,
`processor_t::check_interrupt` and `cfg_t::force_override`).  The adapter also
had `_ztt` appended to its ISA string.

This produced `AME_spike/difftest/build/riscv64-spike-so`, which exports the
legacy `difftest_init`/`difftest_regcpy`/`difftest_exec` family.  It can be
loaded and initialized after giving AME_spike's `sim_t` a dummy ELF argument
(AME_spike requires a binary at construction time; the adapter normally starts
without one).

This legacy adapter is **not yet validated as an XSAI reference**:

- it exports the older `diff_context_t` ABI, not the newer `ref_state_t` /
  `difftest_init_v2` ABI used by this checkout's XSAI DiffTest;
- a quick legacy-ABI test could read the reference PC but `difftest_exec` did
  not advance it in that minimal harness, so the stepping path is not yet
  demonstrated;
- the matrix/AME-specific optional reference entry points used by the AME
  difftest are not implemented.

The legacy `.so` is therefore experimental.  The standalone `spike` executable
remains the validated AME_spike artifact; a full-core reference requires a
port to the current XSAI DiffTest ABI or an AME_spike branch that already
provides it.
