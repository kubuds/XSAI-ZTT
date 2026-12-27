# XSAI Difftest 参考模型与 Ztt v0.6 适配现状

日期：2026-12-27

本文件记录在推进 XSAI `ref_state_t` / `difftest_init_v2` 参考模型适配时的
调查结果。当前目标是让 Ztt v0.6 能在 XSAI 全核仿真中作为参考模型运行，
同时补齐启动、负载加载和仿真入口。

## 1. 已确认的事实

- `OpenXiangShan/AME_spike` 当前只有一个 `ztt-v0.6-dev` 分支，未发现
  `difftest`、`ref_state_t` 或 `difftest_init_v2` 的实现。
- `AME_spike` 独立模拟器可以执行 Ztt v0.6，当前已有的 local legacy
  `difftest` 适配器基于旧 `diff_context_t` ABI。
- `OpenXiangShan/riscv-isa-sim` 当前 master 的源码树中没有 AME/Ztt
  路径；其 `v2026.11.r1` release 仍以 XiangShan 基础参考模型为主。
- `OpenXiangShan/NEMU` 当前 master 已实现 `difftest_init_v2`，但其 AME
  代码仍使用 `macquire`、`msettile` 等旧助记符，未发现 Ztt v0.6 的
  `ame.acquire`、`mls.1r` 等指令表。NEMU 可作为 Difftest ABI 参考，但不能
  直接作为 Ztt v0.6 参考模型。
- XSAI 的 Difftest AME 支持来自
  [OpenXiangShan/difftest PR #909](https://github.com/OpenXiangShan/difftest/pull/909)
  和 [XSAI PR #96](https://github.com/OpenXiangShan/XSAI/pull/96)，但其
  `DiffMatrixCSRState` 目前位于 `if (HasMatrixExtension)` 下。Ztt v0.6
  使用的 `HasZtt` 路径尚未加入对应的 Difftest 状态。
- 当前 `ZttConfig` 的 `DebugOptions.EnableDifftest` 是 `false`，因此它
  本身还不是一个可用于全核 Difftest 的配置。
- XSAI-ready-to-run 的预编译 `riscv64-spike-so` 导出旧 `difftest_init`，
  其符号中仍有 `get_regs(diff_context_t*)`，不是当前 v2 ABI；预编译
  NEMU 有 `difftest_init_v2`，但其构建时间早于后续 Ztt 支持。

## 2. 结论

当前不存在可直接使用的“适配 XSAI v2 ABI 的 AME_spike 分支/参考库”。
要实现目标，需要同时完成以下工作：

1. 为 Ztt 增加可用于全核仿真的配置：打开 `EnableDifftest`，并明确
   选择需要比较的 Ztt CSR、M/Acc 状态；
2. 为 Ztt 增加 Difftest 状态/检查路径；不能直接复用旧矩阵扩展的
   `DiffMatrixCSRState`；
3. 为 AME_spike 实现 XSAI v2 ABI 适配层，至少覆盖
   `difftest_init_v2`、`ref_state_t` 的 GPR/FPR/向量/CSR/PC 同步和
   `difftest_exec`；若需要完整 Ztt 比较，还需扩展矩阵状态或使用
   AME replay 接口；
4. 构建 XSAI 全核仿真器，接入启动/workload 加载入口，并用
   Ztt 程序验证。

## 3. 待实现工作的优先级

1. **先建立 Ztt 全核配置和启动入口**：可先用
   `EnableDifftest=false` 验证负载加载、ABI 和启动流程。
2. **再实现 Difftest ABI 适配层**：从 AME_spike 现有旧 ABI 适配器
   派生 v2 兼容接口，并与 XSAI 的 `ref_state_t` 大小和字段对齐。
3. **最后加入 Ztt 状态检查**：依据 AME Difftest 的实际 replay/compare
   接口补充 M/Acc 与 Ztt CSR 检查，避免只检查基础寄存器导致误通过。

这一步存在较大的工程不确定性，尤其是 Ztt 矩阵寄存器状态的比较方式。
在未完成前，不应把现有的 AME_spike standalone 支持描述为全核
Difftest 支持。
