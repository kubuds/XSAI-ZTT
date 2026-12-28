# AME_spike 的 XSAI `ref_state_t` / `difftest_init_v2` 适配

日期：2026-12-28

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
本地适配。2026-12-28，该适配库已经与 XSAI 全核 Verilator 仿真器一起完成
了 1 核 `ztt-smoke.elf` 的 Spike-vs-RTL Difftest；结果见
[full-core-sim.md](full-core-sim.md)。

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
  读写逻辑。Spike 在 `FS`/`VS` 关闭时拒绝写入 FP/vector 状态的 dirty 位，
  因此 `set_regs_v2` 在加载期间临时打开 `mstatus`/`sstatus`/`vsstatus`
  的 `FS`/`VS`，加载完成后按 `vsstatus`、`sstatus`、`mstatus` 的顺序恢复
  DUT 原始状态（`mstatus` 最后写回）。这样既避免 dirty 断言，也不会把
  ABI 同步前的 `mstatus.MS=Initial` 和 `FS`/`VS` 关闭状态改写掉。
- 同时修复了编译中暴露的旧适配器细节：`vsscratch` 通过 CSR map 读取，
  `fflags`/`frm`/`vxsat` 使用 `write` 方法；并从 ISA 字符串中去掉了
  AME_spike 解析器不支持的 `sdtrig` 扩展名。
- 修复了 `htif_t` 的向量构造路径。该路径会在 XSAI 自身完成 `getopt`
  解析后再次调用 `getopt_long`，受全局解析状态影响会在空字符串处失败；
  适配器直接使用构造参数 `targs`，避开第二次解析。补丁包含
  `fesvr/htif.cc`。

## 构建与 ABI 测试

构建参考库：

```bash
cd "$AME_SPIKE"
make -C difftest CPU=XIANGSHAN CXX=g++ CC=gcc -j8
```

编译 AME_spike 需要支持 `__bf16` 的编译器。本次构建使用 conda GCC 13.4
（主机 GCC 12 会报 `unknown type name '__bf16'`；Clang 13 不支持该类型，
Clang 18 在该代码路径上触发 backend fatal error）。同时需要 Boost 头文件和
库；本次把 Boost 前缀放在 `$HOME/tools/boost-prefix`，并通过
`CPLUS_INCLUDE_PATH` 提供头文件。产物为
`difftest/build/riscv64-spike-so`。

ABI 测试使用 XSAI 生成的 `refproxy.h`/`difftest-state.h` 布局加载该
共享库，执行 `difftest_init_v2(1400)`，检查 GPR/FPR/VRF/PC/CSR/FCSR/向量 CSR/
trigger 状态往返，并在导出可选 AME replay 状态接口时做一次保存/恢复往返；
随后通过 `difftest_memcpy`/`difftest_exec` 执行 `ame.acquire` 和
`csrr x3, ameown`，检查 PC 推进、`x3=1` 和 Ztt 状态变化；该执行状态的
`mstatus`/`sstatus` 中 `FS`/`VS` 初始为关闭，用于验证 `set_regs_v2` 的
临时打开与恢复逻辑，并检查执行后 `FS`/`VS` 仍为关闭、`MS=Initial` 且
`ame.acquire` 不会把 MS 置为 Dirty。随后执行 `ame.release` 并读取
`ameown=0`，然后恢复保存的 replay state，确认 `ameown` 恢复为 1：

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
`set_regs_v2` 在加载 FP/vector 状态前临时打开 `FS`/`VS`，加载后恢复
DUT 原本的 `vsstatus`/`sstatus`/`mstatus`；否则 Spike 的 `sstatus` 写入会
清除 `mstatus.MS`，或者 dirty 断言会拒绝 FP/vector CSR 写入。恢复完成后
`MS=Initial` 在首次 Ztt 指令时仍可见。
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

- AME_spike 的 Ztt M/Acc 内部寄存器、datatype、ownership 等完整 Ztt
  state 仍不在 1400 字节标准 `ref_state_t` 中；可选 replay 状态接口已经
  实现并通过 ABI 测试，但尚未在真实 XSAI 全核 replay 流程中触发；
- AME_spike 不支持 Sdtrig 执行；v2 适配层保存/恢复
  `tselect`/`tdata1`/`tinfo` 影子状态仅用于 ABI 同步，调试触发行为本身
  仍未实现；
- 本次全核 Difftest 只运行了单核 `ame.acquire`/`msettyp`/`ame.release`
  冒烟 ELF，尚未覆盖完整 138 条指令、内核或 OpenBLAS/llama.cpp 负载、
  多核启动、全核 PMP/TLB/异常负载，以及 `tohost` 主机退出；
- ABI 测试覆盖了 `init_v2`、`regcpy`、单条 Ztt `difftest_exec` 和 replay
  状态保存/恢复，但还没有在真实 XSAI 全核 replay 流程中验证异常交互和
  多次 replay。

因此当前可以记录“1 核完整 XSAI 全核 Difftest 冒烟通过”，但不能据此
声明所有 Ztt 内部状态、异常和负载场景都已完成全核验证。
