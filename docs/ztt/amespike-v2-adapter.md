# AME_spike 的 XSAI `ref_state_t` / `difftest_init_v2` 适配

日期：2026-12-27

## 状态

在 `sources/AME_spike` 中实现了本地 XSAI v2 ABI 适配层，保留原有旧 ABI
（`difftest_init` + `diff_context_t`），新增：

- `difftest_init_v2(unsigned size)`
- `ref_state_t` 对应布局的 `difftest_regcpy` 分支
- `ref_state_t` ABI 单元测试

适配层以补丁形式保存在：

- `docs/ztt/software/amespike-v2.patch`
- `docs/ztt/software/ame-spike-v2-abi-test.cpp`

上游 `OpenXiangShan/AME_spike` 当前仍没有现成的 v2 适配分支；这里的实现是
本地适配。

## XSAI 侧 `ref_state_t` 布局

使用 Ztt Difftest 配置进行 `DifftestModule.collect` 后生成的
`build/generated-src/difftest-state.h` 包含以下状态宏（本次通过临时在
`ZttDifftestTopElabTest` 中调用 collect 生成；提交的测试只验证 elaboration）。

- `CONFIG_DIFFTEST_ARCHINTREGSTATE`
- `CONFIG_DIFFTEST_ARCHFPREGSTATE`
- `CONFIG_DIFFTEST_ARCHVECREGSTATE`
- `CONFIG_DIFFTEST_HCSRSTATE`
- `CONFIG_DIFFTEST_VECCSRSTATE`
- `CONFIG_DIFFTEST_FPCSRSTATE`
- `CONFIG_DIFFTEST_TRIGGERCSRSTATE`

没有 `CONFIG_DIFFTEST_MATRIXCSRSTATE`、`CONFIG_DIFFTEST_MCFGSTATE` 和
`CONFIG_DIFFTEST_SSPCSRSTATE`。按这批宏编译的 `ref_state_t` 大小为
**1400 字节**，偏移如下：

| 字段 | 偏移 | 内容 |
|---|---:|---|
| `xrf` | 0 | 32 × 64-bit GPR |
| `frf` | 256 | 32 × 64-bit FPR |
| `csr` | 512 | 18 个 CSR/特权字段 |
| `pc` | 656 | PC |
| `hcsr` | 664 | 17 个 H 扩展状态字段 |
| `vrf` | 800 | 32 × 128-bit 向量寄存器 |
| `vcsr` | 1312 | 7 个向量 CSR 字段 |
| `fcsr` | 1368 | FCSR |
| `triggercsr` | 1376 | tselect/tdata1/tinfo |

## 适配实现

- 新文件 `difftest/refstate_v2.h` 定义与上述布局一致的
  `ame_ref_state_v2_t`，并用 `static_assert` 固定大小和偏移。
- `difftest_init_v2` 校验 `size == sizeof(ame_ref_state_v2_t)` 后建立
  AME_spike 参考模型；若大小不一致直接报错退出。
- `difftest_regcpy(void*, bool, bool)` 根据初始化模式在 v2 和旧 ABI
  之间选择。
- v2 映射复用 AME_spike 已有的 `get_regs`/`set_regs` 实现，不复制寄存器
  读写逻辑。v2 写入时会先应用 `mstatus`/`sstatus`/`vsstatus`，避免
  FP/vector CSR 写入触发 Spike 的 `FS`/`VS` dirty 断言。
- 同时修复了编译中暴露的旧适配器细节：`vsscratch` 通过 CSR map 读取，
  `fflags`/`frm`/`vxsat` 使用 `write` 方法；并从 ISA 字符串中去掉了
  AME_spike 解析器不支持的 `sdtrig` 扩展名。

## 构建与 ABI 测试

构建参考库：

```bash
cd "$AME_SPIKE"
make -C difftest CPU=XIANGSHAN CXX=g++ CC=gcc -j8
```

本环境没有 clang++，因此使用 g++ 构建；产物为
`difftest/build/riscv64-spike-so`。

ABI 测试使用 XSAI 生成的 `refproxy.h`/`difftest-state.h` 布局加载该
共享库，执行 `difftest_init_v2(1400)`，检查 GPR/FPR/VRF/PC/CSR/FCSR/向量 CSR/
trigger 状态往返，并在导出可选 AME replay 状态接口时做一次保存/恢复往返；
随后通过 `difftest_memcpy`/`difftest_exec` 执行 `ame.acquire` 和
`csrr x3, ameown`，检查 PC 推进、`x3=1` 和 Ztt 状态变化；再执行
`ame.release` 并读取 `ameown=0`，然后恢复保存的 replay state，确认
`ameown` 恢复为 1：

```bash
cd "$XSAI"
g++ -std=c++17 \
  -Ibuild/generated-src \
  -Idifftest/config \
  -Idifftest/src/test/csrc/common \
  -Idifftest/src/test/csrc/difftest \
  -Idifftest/src/test/csrc/plugin \
  docs/ztt/software/ame-spike-v2-abi-test.cpp \
  -o /tmp/ame-spike-v2-abi-test -ldl
/tmp/ame-spike-v2-abi-test "$AME_SPIKE/difftest/build/riscv64-spike-so"
```

本次结果：

```text
sizeof(ref_state_t)=1400
ame_replay_state_size=3232
Ztt exec: replay restore recovered ameown
v2 ABI round-trip errors=0
```

测试会检查输出中 `mstatus`/`sstatus` 被 Spike 归一化的固定位只比较
`FS`/`VS` 位。适配层为 `tselect`/`tdata1`/`tinfo` 保存 v2 影子状态，
因此三者现在均完成严格往返检查；但 AME_spike 仍不执行 Sdtrig 触发行为。
`set_regs_v2` 在调用 `set_regs` 后重新写回完整 `mstatus`，因为 Spike 的
`sstatus` 写入会清除 `mstatus.MS`；否则 v2 ABI 加载的 MS=Initial 会在首次
Ztt 指令时被视为非法。
`tselect`、GPR/FPR/VRF、PC、`mepc`、`mcause`、`fcsr`、向量 CSR 和 trigger
状态均完成往返。

## AME replay 状态接口

适配层实现了 XSAI `refproxy` 可选加载的三个符号：

- `difftest_ame_replay_state_size`；
- `save_ame_replay_state`；
- `restore_ame_replay_state`。

状态内容是 AME_spike 的完整 `processor_t::ZTU`（M/Acc 寄存器、datatype、
`amestatus`/AMES 权限、`amefflags`/`amexsat` 和 ownership），当前构建
`sizeof(ztt_unit_t)=3232`。该接口用于 XSAI replay 快照保存/恢复；本次
ABI 测试验证了符号存在和保存/恢复往返，但尚未在真实 XSAI 全核 replay
流程中触发。

## 仍未完成

- 尚未完成 XSAI 全核仿真器的构建、启动、负载加载和 Spike-vs-RTL
  Difftest 运行；
- AME_spike 不支持 Sdtrig 执行；v2 适配层现在保存/恢复
  `tselect`/`tdata1`/`tinfo` 影子状态用于 ABI 同步，但调试触发行为本身
  仍未实现；
- 本次验证了 `init_v2`、`regcpy`、可选 replay 状态 ABI，以及单条 Ztt
  `ame.acquire` 的 `difftest_memcpy`/`difftest_exec` 执行；尚未在真实 XSAI
  启动流程中验证多核启动、内存加载和异常交互。

在这些项目完成前，不能将本适配层描述为“已完成 XSAI 全核 DiffTest”。
