# XSAI Difftest 参考模型与 Ztt v0.6 适配现状

日期：2026-12-28

本文件记录 XSAI `ref_state_t` / `difftest_init_v2` 参考模型适配的当前状态。
详细实现和 ABI 测试见 [amespike-v2-adapter.md](amespike-v2-adapter.md)。

## 上游调查结论

- `OpenXiangShan/AME_spike` 当前只有 `ztt-v0.6-dev` 分支，未发现上游
  `difftest`、`ref_state_t` 或 `difftest_init_v2` 实现。
- `AME_spike` 独立模拟器可以执行 Ztt v0.6；其旧 `difftest` 适配器基于
  `diff_context_t` ABI。
- `OpenXiangShan/riscv-isa-sim` 当前 master 源码树中没有 AME/Ztt 路径。
- `OpenXiangShan/NEMU` 当前 master 支持 `difftest_init_v2`，但其 AME
  代码仍使用旧助记符，不是 Ztt v0.6 参考模型。
- XSAI 的 Difftest AME 支持来自
  [difftest PR #909](https://github.com/OpenXiangShan/difftest/pull/909)
  和 [XSAI PR #96](https://github.com/OpenXiangShan/XSAI/pull/96)；
  `DiffMatrixCSRState` 只在 `HasMatrixExtension` 下实例化，Ztt 路径没有
  对应的矩阵状态。
- XSAI-ready-to-run 的 `riscv64-spike-so` 导出旧 `difftest_init` ABI；
  其预编译 NEMU 有 `difftest_init_v2`，但构建时间早于 Ztt 支持。

## 本地实现

在 `sources/AME_spike` 中完成了基础 v2 适配：

- 新增 `difftest_init_v2` 和按初始化模式切换的 `difftest_regcpy`；
- 定义并固定了 1400 字节的 `ame_ref_state_v2_t` 布局，对应 XSAI 的
  `ref_state_t`；
- `ZttDifftestConfig` 打开 `EnableDifftest`，`ZttDifftestTopElabTest`
  验证带 Difftest 的完整 `XSTop` elaboration；
- ABI 往返测试返回 `v2 ABI round-trip errors=0`；
- `set_regs_v2` 在加载 FP/vector 状态时临时打开 `FS`/`VS`，并在加载后恢复
  DUT 原始 `vsstatus`/`sstatus`/`mstatus`，因此可以在 `FS`/`VS` 关闭的
  DUT 状态上同步初始状态；
- `htif_t` 向量构造路径改为直接使用 `targs`，避免第二次 `getopt_long`
  解析；
- 2026-12-28，XSAI 全核 Verilator 仿真器完成构建；AME_spike 作为参考库
  完成了 1 核 `ame.acquire`/`msettyp`/`ame.release` 冒烟 ELF 的
  Spike-vs-RTL Difftest（620 条提交指令、5000 周期、退出码 0，无状态不匹配）。

补丁和测试位于 `docs/ztt/software/amespike-v2.patch` 与
`docs/ztt/software/ame-spike-v2-abi-test.cpp`。

## 仍需完成

- 全核 Difftest 当前只覆盖单核 `ame.acquire`/`msettyp`/`ame.release` 冒烟
  ELF；完整 138 条指令、内核/大负载、多核启动、PMP/TLB/异常负载和
  `tohost` 主机退出尚未验证；
- AME_spike 的 Ztt M/Acc 内部状态不在 1400 字节标准 `ref_state_t` 中；
  可选 `ref_ame_replay_state_*` 已实现完整 Ztt state 快照并通过 ABI 测试，
  但尚未在真实 XSAI replay 流程中验证；
- AME_spike 不支持 Sdtrig 执行；v2 适配层用影子状态保存/恢复 trigger CSR，
  但触发执行行为仍未实现；
- 真实全核启动流程中的异常交互、多次 replay 和 replay 后继续执行尚未验证。

因此当前状态是“基础 v2 ABI 适配、真实 1 核全核冒烟 Difftest 已通过”，
但不是“所有 Ztt 内部状态和异常场景的全核 DiffTest 均已完成”。
