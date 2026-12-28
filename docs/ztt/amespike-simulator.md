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
- A C++ compiler with `__bf16` support.  The remote build used conda GCC 13.4;
  GCC 12 rejects `__bf16`, and Clang 13/18 are not usable for this build.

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

1. writes `mstatus.MS` (bits 26:25) to enable the Ztt/AME state;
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
The XSAI decode stage rejects Ztt instructions through the CSR-provided
`msIsOff` signal (tested in `ZttDecodeAllTest`).

The XSAI MS path now distinguishes state-changing from read-only Ztt
instructions.  `ZttStateDirty` uses the Ztt decode masks to mark only
state-modifying operations as `dirtyMs`; operations such as `ame.acquire`,
`ame.release`, `agettyp`, `mgettyp`, `mss.1r` and `mmove*.x.m` do not dirty
state.  The Ztt issue unit's `msInit` pulse is captured by `ZttFU`, carried
through `ExeUnit`/ROB commit data, and applied by the CSR module to set
`mstatus.MS` (and `vsstatus.MS` in virtual mode) back to Initial on a new
acquisition or owner release.  `ZttStateDirtyTest` and
`ZttMstatusDirtyTest` check the classification and the module transition, and
the full-core smoke Difftest validates the combined Rename/ROB/CSR path.

## XSAI DiffTest v2 适配

本地已实现基础 `ref_state_t` / `difftest_init_v2` 适配层，并通过
GPR/FPR/VRF/PC/CSR/FCSR 等状态的 ABI 往返测试；详细内容、补丁和构建命令见
[amespike-v2-adapter.md](amespike-v2-adapter.md)。

完整 XSAI Verilator 仿真器已经构建完成，并在 1 核 `ztt-smoke.elf` 上完成了
Spike-vs-RTL Difftest：最终统计为 620 条提交指令、5000 周期、退出码 0，
无状态不匹配。详细构建、运行和限制见 [full-core-sim.md](full-core-sim.md)。

当前仍未完成的是完整 138 条指令/内核/OpenBLAS/llama.cpp 负载、多核启动、
全核 PMP/TLB/异常负载和 `tohost` 主机退出；`ame.acquire`/`csrr ameown`
以及 replay state 恢复的 `difftest_exec` 检查已通过适配层 ABI 测试，但真实
XSAI 全核 replay 流程尚未触发。AME_spike 不支持 Sdtrig 执行；v2 适配层通过
影子状态保存/恢复 trigger CSR，但触发执行行为仍未实现。旧的
`diff_context_t` ABI 仍保留用于兼容。
