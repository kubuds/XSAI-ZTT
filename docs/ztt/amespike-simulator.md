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

## XSAI DiffTest v2 适配

本地已实现基础 `ref_state_t` / `difftest_init_v2` 适配层，并通过
GPR/FPR/VRF/PC/CSR/FCSR 等状态的 ABI 往返测试；详细内容、补丁和构建命令见
[amespike-v2-adapter.md](amespike-v2-adapter.md)。

当前仍未完成的是全核仿真构建与启动、负载加载、`difftest_exec` 的真实启动
路径验证，以及真实 XSAI replay 流程中的可选 AME replay 状态接口验证；
`ame.acquire`/`csrr ameown` 以及 replay state 恢复的 `difftest_exec` 检查已通过适配层 ABI 测试。AME_spike 不支持
Sdtrig 执行；v2 适配层通过影子状态保存/恢复 trigger CSR，但触发执行行为
仍未实现。旧的
`diff_context_t` ABI 仍保留用于兼容；在完成上述验证前，不能将其描述为
已通过全核 DiffTest。
