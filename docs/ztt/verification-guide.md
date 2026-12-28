---
title: "AME Ztt v0.6 XSAI 原型"
subtitle: "验证、编译与测试指南"
lang: zh-CN
date: "2026-12-28"
toc-title: "目录"
---

# 1. 文档目的

本文说明如何在当前工作区验证 AME Ztt v0.6 的 XSAI 原型，以及如何编译
和运行相关测试。它覆盖：

- XSAI 的 `ZttConfig` 构建与定向回归；
- 独立 Ztt 测试；
- 完整 `XSTop` SoC 的 elaboration；
- AME_spike 独立模拟器的构建和最小 Ztt 程序运行；
- 当前性能测量的复现方式；
- 已知限制及其对验证结论的影响。

本文描述的是一个**原型级 RTL/SoC 集成**，不是生产级 Ztt 核心。
`XSTop` 已经完成完整 Verilator 构建，并在单核 `ztt-smoke.elf` 上完成了
Spike-vs-RTL Difftest 冒烟；但完整 138 条指令负载、多核启动、全核
PMP/TLB/异常负载和全核性能评估仍未覆盖。

# 2. 当前交付与验证结论

当前分支：`feat/ztt-v0.6-futaba`。

当前已经取得的验证结果：

| 验证项 | 结果 |
|---|---|
| v0.6 指令编码 | 138/138 条进入 XSAI decode |
| 独立 Ztt 测试 | 最近一次完整运行 62/62；当前工作树重新运行了受影响模块 |
| XSAI Ztt 集成测试 | 共 83 项；完整 16 项 `ZttIntegrationTest` 曾通过；后续新增用例逐项运行 |
| 完整 `XSTop` SoC elaboration | 通过（CHIRRTL 目标；Ztt、无 Ztt 和 Difftest 配置） |
| `Backend` elaboration | 通过 |
| AME_spike 独立模拟器 | 构建成功，11 个单元测试程序退出码 0，最小 Ztt 程序通过 |
| XSAI 兼容的 `riscv64-spike-so` | 基础 v2 适配、ABI/replay 状态测试和 1 核全核 Difftest 冒烟通过；Sdtrig 和完整 Ztt 内部状态仍未覆盖 |
| 全核 Verilator 仿真 | 完成构建；1 核 `ztt-smoke.elf` 的 Spike-vs-RTL Difftest 通过（620 条提交指令/5000 周期） |
| 全核性能 | 尚未测量 |

最后一次完整独立 Ztt 套件运行在较早提交上完成；当前分支上的定向回归
（`ZttIssueTest`、`ZttMemTest`、`ZttCoreMemTest`、`ZttCoreTest`）通过。
XSAI 侧的完整 16 项 `ZttIntegrationTest` 运行约 55 分钟；新增测试在其后
逐个加入并运行。当前树上重新运行了 `ZttStateDirtyTest`、
`ZttMstatusDirtyTest`、`XSTopNoZttElabTest` 和 `ZttRobExceptionTest`，
均通过；1 核全核 smoke 结果见第 7.4 节。

# 3. 环境准备

以下命令假设工作区根目录为：

```bash
export WS=/home/w/Documents/deepseek-harness/default-workspace
export XSAI=$WS/xiangshan-ame/xsai-ztt
export TOOLS=$WS/xiangshan-ame/tools
```

建议先设置工具使用的 Java 用户目录和 PATH：

```bash
export HOME=$WS
export JAVA_TOOL_OPTIONS="-Duser.home=$WS"
export PATH=$TOOLS:$TOOLS/src/verilator-5.048/bin:$PATH
export VERILATOR_ROOT=$TOOLS/src/verilator-5.048
```

如果是全新 checkout，先初始化子模块：

```bash
cd "$XSAI"
make init
```

已使用的工具版本包括：

| 工具 | 版本/位置 |
|---|---|
| Mill | 0.12.3 |
| Java | 21 |
| Verilator | 5.048 |
| Chisel | 6.7.0 |
| chiseltest | 6.0.0 |
| RISC-V binutils | `$TOOLS/binutils-prefix` |
| AME_spike | `$TOOLS/amespike-install/bin/spike` |

# 4. 快速验证清单

建议按下列顺序验证。每一步都应在 `$XSAI` 目录执行。

1. 编译 XSAI：

   ```bash
   cd "$XSAI"
   mill -i -Djvm-xmx=16G xiangshan.compile
   ```

2. 运行全部 138 条编码和 CSR 窗口的 decode 测试：

   ```bash
   mill -i -Djvm-xmx=16G xiangshan.test.testOnly xiangshan.ZttDecodeAllTest
   ```

3. 运行 `ZttFU` 的完整 16 项集成测试（耗时约 55 分钟）：

   ```bash
   mill -i -Djvm-xmx=16G xiangshan.test.testOnly xiangshan.ZttIntegrationTest
   ```

4. 运行内存引擎、TLB 和外部内存路径测试：

   ```bash
   mill -i -Djvm-xmx=16G xiangshan.test.testOnly \
     xiangshan.ZttMemEngineTest \
     xiangshan.ZttMemEngineTlbTest \
     xiangshan.ZttMemPathIntegrationTest \
     xiangshan.ZttExeUnitTlMemTest
   ```

5. 运行完整 `XSTop` SoC 的 elaboration：

   ```bash
   mill -i -Djvm-xmx=24G xiangshan.test.testOnly xiangshan.ZttTopElabTest
   ```

6. 运行不带 Ztt 的 `XSTop` elaboration 回归：

   ```bash
   mill -i -Djvm-xmx=24G xiangshan.test.testOnly xiangshan.XSTopNoZttElabTest
   ```

7. 运行 Difftest-enabled `XSTop` elaboration：

   ```bash
   mill -i -Djvm-xmx=24G xiangshan.test.testOnly xiangshan.ZttDifftestTopElabTest
   ```

8. 运行 AME_spike 的最小 Ztt 程序，见第 7 节。

## 4.1 运行当前 XSAI Ztt 测试类

可用下面的命令列出并运行所有 `Ztt*Test` 类：

```bash
cd "$XSAI"
classes=$(grep -hoE 'class +Ztt[A-Za-z0-9]+Test' src/test/scala/xiangshan/*.scala \
  | awk '{print "xiangshan." $2}' | sort -u)
echo "$classes"
mill -i -Djvm-xmx=16G xiangshan.test.testOnly $classes
```

注意：这个命令会运行全部类，耗时可能较长；如果当前 Mill/ScalaTest 版本
不接受把多个类名一次传给 `testOnly`，则逐个运行即可。日常验证建议先运行
`ZttDecodeAllTest`、`ZttIntegrationTest`、`ZttTopElabTest` 以及本次修改
涉及的具体测试类。

# 5. XSAI 构建与测试说明

## 5.1 编译

`mill xiangshan.compile` 编译主代码。测试代码会在运行 `testOnly` 时按需
编译。

## 5.2 decode 与指令覆盖

- `ZttDecodeAllTest`：验证 138 条 v0.6 编码映射到 `FuType.ztt` / `IMM_ZTT`，
  验证 Ztt CSR 窗口，以及 `mstatus.MS` 关闭时的 decode 拒绝。
- `ZttIntegrationTest`：覆盖管理指令、M 类型状态、标量/M 互转、算术、
  FP32 math、2D matrix、`mex`/CSR 路径和本地内存等 16 个用例。
- 新增的独立 XSAI 测试按指令族或路径拆分，例如：
  `ZttAbsIntegrationTest`、`ZttAbsDiffIntegrationTest`、
  `ZttCompareIntegrationTest`、`ZttGatherIntegrationTest`、
  `ZttScatterIntegrationTest`、`ZttConvIntegrationTest`、
  `ZttMemEngineTlbTest`、`ZttMstatusDirtyTest`、`ZttStateDirtyTest`、
  `XSTopNoZttElabTest`、`ZttDifftestTopElabTest`、`ZttRobExceptionTest` 等。
  `XSTopNoZttElabTest` 是不启用 Ztt 的完整 SoC elaboration 回归，
  `ZttDifftestTopElabTest` 验证打开 Difftest 的完整 SoC elaboration。
  `ZttMemEngineTlbTest` 还检查 TLB page/guest-page/access fault 输出和注入的
  PMP 失败，`ZttPmpCheckerTest` 检查真实 `PMPChecker` 的 locked M-mode
  no-permission 拒绝，`ZttPmpCsrTest` 检查通过 distributed CSR 编程的
  `pmpcfg0`/`pmpaddr0` 能拒绝访问，`ZttPmpEngineTest` 通过 CSR 编程并检查
  该真实拒绝经 `pmpFail` 到达 `ZttMemEngine` access fault，
  `ZttExeUnitMemPortTest` 检查
  load page/guest-page/access fault 和 store page/guest-page/access fault 到达
  ExeUnit exception vector，
  `ZttRobExceptionTest` 检查 Ztt page fault 通过 `ExceptionGen` writeback
  group 到达 ROB 异常输出。

## 5.3 测试执行后端

- 多数直接 `ZttFU` 小测试使用 Treadle。
- 涉及 ClockGate 的 `ExeUnit` 测试使用 Verilator 注释。
- `ZttMemPathIntegrationTest` 和 `ZttExeUnitTlMemTest` 使用 Verilator；
  Treadle 下相同路径过慢。
- 首次 Verilator 编译会花几十秒；后续运行较快。

## 5.4 全 SoC elaboration

`ZttTopElabTest` 构造完整 `XSTop`、使用 `ZttConfig`，并让 `ChiselStage`
输出 CHIRRTL 到 `build/ztt-top`：

```bash
mill -i -Djvm-xmx=24G xiangshan.test.testOnly xiangshan.ZttTopElabTest
```

成功输出表示 Diplomacy 拓扑、MemBlock 连接和专用 Ztt DTLB 连接在完整 SoC
结构中闭合。无 Ztt 的回归：

```bash
mill -i -Djvm-xmx=24G xiangshan.test.testOnly xiangshan.XSTopNoZttElabTest
```

Difftest 配置的完整 SoC 回归：

```bash
mill -i -Djvm-xmx=24G xiangshan.test.testOnly xiangshan.ZttDifftestTopElabTest
```

这些测试都**不是** Verilog 全核仿真，也不代表全核功能正确。

# 6. 独立 Ztt 测试

独立 Ztt 测试位于 `ztt/test/scala/ztt/`。完整运行：

```bash
cd "$XSAI"
mill -i -Djvm-xmx=16G ztt.test
```

完整套件包含较慢的 Treadle math 测试。当前工作树重新运行过的定向模块：

```bash
for t in ztt.ZttIssueTest ztt.ZttMemTest ztt.ZttCoreMemTest ztt.ZttCoreTest; do
  mill -i -Djvm-xmx=16G ztt.test.testOnly "$t"
done
```

这些模块用于确认 `ZttIssue`、`ZttMem`、`ZttCore` 的接口修改和异常输出
没有破坏独立核心路径。

# 7. AME_spike 构建与运行

## 7.1 源码和构建产物

AME_spike 源码位于：

```text
$WS/xiangshan-ame/sources/AME_spike
```

构建和依赖细节见 `docs/ztt/amespike-simulator.md`。当前可执行文件位于：

```text
$TOOLS/amespike-install/bin/spike
```

## 7.2 运行 AME_spike 单元测试

```bash
cd "$WS/xiangshan-ame/sources/AME_spike/build"
make check
```

预期退出码为 0。测试包括 `ztt_encoding`、`ztt_decode`、`ztt_semantics`、
`ztt_validation`、`ztt_atomicity`、`ztt_execute`、`ztt_state`、
`ztt_issue_regression`、`ztt_reference`、`ztt_fp_semantics` 和
`check-opcode-overlap`。

## 7.3 运行最小 Ztt 程序

仓库提供了：

- `docs/ztt/amespike-smoke.S`
- `docs/ztt/amespike-smoke.ld`

程序会：

1. 写 `mstatus.MS`（第 25 位）使能 AME/Ztt 状态；
2. 执行 `ame.acquire`；
3. 执行 `msettyp` 将 M0 设为 int32；
4. 执行 `ame.release`；
5. 通过 HTIF `tohost` 退出。

使用工作区的 RISC-V binutils 汇编和链接：

```bash
export BU=$TOOLS/binutils-prefix
export LD_LIBRARY_PATH="$BU/usr/lib/x86_64-linux-gnu${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"

$BU/usr/bin/riscv64-linux-gnu-as -march=rv64gc \
  -o /tmp/ztt-smoke.o docs/ztt/amespike-smoke.S
$BU/usr/bin/riscv64-linux-gnu-ld \
  -T docs/ztt/amespike-smoke.ld \
  -o /tmp/ztt-smoke.elf /tmp/ztt-smoke.o

$TOOLS/amespike-install/bin/spike \
  --isa=rv64imafdc_ztt \
  /tmp/ztt-smoke.elf
```

预期退出码为 0。若 `mstatus.MS` 未使能，AME_spike 会对 `ame.acquire`
报告 `trap_illegal_instruction`；这属于规范行为。

## 7.4 AME_spike 与 XSAI DiffTest

AME_spike 的本地基础适配层已支持 XSAI 的 `ref_state_t` /
`difftest_init_v2` ABI，`ref_state_t` 大小为 1400 字节；ABI 往返测试通过。
详细布局、构建和测试命令见 [amespike-v2-adapter.md](amespike-v2-adapter.md)。
可选 AME replay 状态接口已实现完整 Ztt state 保存/恢复，并完成 ABI 往返
检查；适配层 ABI 测试也通过 `difftest_exec` 执行了 `ame.acquire`/CSR
读取，并在 `ame.release` 后恢复 replay state 验证 `ameown`。测试把执行状态
的 `FS`/`VS` 初始设为关闭，以验证 `set_regs_v2` 的临时打开/恢复路径。

2026-12-28 已完成 `ZttDifftestConfig` 全核 Verilator 构建，并在 1 核
`ztt-smoke.elf` 上通过 Spike-vs-RTL Difftest：620 条提交指令、5000 周期、
退出码 0，无状态不匹配。该运行经过真实 issue/ROB 路径和
`mstatus.MS` Dirty/Initial 转换路径；当前仍未覆盖完整 138 条指令、大负载、
多核启动、全核 PMP/TLB/异常负载、真实 replay 流程和 Sdtrig。构建、命令和
详细限制见 [full-core-sim.md](full-core-sim.md)。

# 8. 性能测量复现

## 8.1 ZttFU 到 TLRAM 的 16-beat 路径

```bash
mill -i -Djvm-xmx=24G xiangshan.test.testOnly xiangshan.ZttMemPathIntegrationTest
```

测试会输出类似：

```text
[ztt-mem-path-bench] mss.1r=99 mls.1r=99
```

该数值包含 16 个 32-bit beat 的 TileLink Get/PutPartial 和引擎响应，
不包含 TLB、L2、cache 分配和系统内存延迟。

## 8.2 stub-TLB 翻译路径

```bash
mill -i -Djvm-xmx=16G xiangshan.test.testOnly xiangshan.ZttMemEngineTlbTest
```

测试会输出类似：

```text
[ztt-tlb-bench] write=7 read=7
```

这是 stub TLB 立即响应条件下的 4 字节写/读延迟。

## 8.3 已记录的性能数据

| 路径 | 测量值 | 说明 |
|---|---:|---|
| `ZttFU` `ame.acquire`/`msettyp`/`mgettyp`/`mmove`/`madd.ew` | 3 cycle | 直接 FU 发射到结果 |
| `ZttFU` `mexp2.ew` | 19 cycle | HardFloat 路径 |
| `ExeUnit` 接受后完成 `ame.acquire` | 2 cycle | 单 FU/多 FU 测试 |
| 16-beat `mss.1r`/`mls.1r` 经 TL 到 `TLRAM` | 99 cycle/操作 | 不含 TLB/L2 |
| 4-byte stub-TLB 写/读 | 7 cycle/操作 | stub TLB，不含真实 DTLB/页表遍历 |

# 9. 文件索引

- 集成说明：`docs/ztt/xsai-integration.md`
- 最终状态与限制：`docs/ztt/final-status.md`
- 性能记录：`docs/ztt/performance.md`
- 内存计划：`docs/ztt/xsai-memory-plan.md`
- AME_spike 说明：`docs/ztt/amespike-simulator.md`
- smoke 程序：`docs/ztt/amespike-smoke.S`、`docs/ztt/amespike-smoke.ld`
- 主测试目录：`src/test/scala/xiangshan/`
- 独立测试目录：`ztt/test/scala/ztt/`
- XSAI 主代码：`src/main/scala/`
- Ztt IP 主代码：`ztt/src/main/scala/ztt/`

# 10. 当前已知限制

当前原型尚未完成下列生产级能力，因此验证时不应把这些项目当作已通过：

1. **访存/PMP/异常全核覆盖**：已实现专用 Ztt DTLB requestor、PMP
   requestor、TL denied/corrupt 处理，以及 TLB/PMP/异常向 Ztt
   load/store exception vector 的传播；`ZttMemEngine`、ExeUnit、PMP 和
   elaboration 级别的测试已通过。全核冒烟负载只执行管理指令，尚未在
   全核中运行 PMP/PMA、TLB 异常和访存异常负载。
2. **ordering/replay/ROB**：Ztt 指令通过 decode 级 `waitForward` 与
   `blockBackward` 保守串行化，避免 Ztt 内部状态被推测回滚；1 核全核
   冒烟已通过真实 issue queue/ROB 路径。显式 replay 序列、异常交互和该
   策略的吞吐代价仍未测量。
3. **全核负载与多核**：当前全核 Difftest 只运行单核
   `ame.acquire`/`msettyp`/`ame.release` 冒烟 ELF，尚未覆盖完整 138 条
   指令、内核、OpenBLAS、llama.cpp 多核启动或长时间运行。
4. **DiffTest 参考模型**：AME_spike 已实现 v2 ABI 适配、ABI 往返和 1 核
   全核冒烟 Difftest；但 Ztt M/Acc 内部寄存器、datatype 和 ownership 不在
   1400 字节标准 `ref_state_t` 中，可选 replay 状态接口也尚未在真实全核
   replay 流程中验证；trigger CSR 状态由 v2 适配层影子保存，但 Sdtrig
   执行尚未支持。
5. **退出与异常**：全核运行通过 `-C` 周期上限结束，`tohost` 主机退出语义
   和全核异常路径场景尚未验证。
6. **全核性能**：`XSTop` 已完成构建，但完整 issue/ROB/cache/TLB 延迟和
   串行化 Ztt 策略的全核吞吐尚未测量。
7. **验证用本地存储**：`ZttLocalMem` 仍是位于 `FuConfig.zttLocalMem` 后的
   验证专用 scratch memory，不是系统内存。
8. **其他未完成项**：AME_spike 的 Sdtrig 执行行为、真实 replay 流程和更大
   规模的多核/内存负载仍需要后续验证。

# 11. 验证失败时先检查

- Mill 命令是否在 `$XSAI` 目录执行；
- `HOME` 和 `JAVA_TOOL_OPTIONS` 是否指向可写工作区；
- `PATH` 是否包含 Verilator 和 Mill 的依赖；
- 32 GB 以下 JVM 是否足够运行 `ZttTopElabTest`（建议 `-Djvm-xmx=24G`）；
- 运行 `ZttMemPathIntegrationTest` 时是否需要 Verilator 编译时间；
- AME_spike 是否用 `--isa=rv64imafdc_ztt`，以及程序是否先写入
  `mstatus.MS`。
