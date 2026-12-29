# XSAI 全核仿真构建与 Ztt 负载入口

日期：2026-12-28

## 当前状态

`ZttDifftestConfig` 的完整 `XSTop` Verilator 仿真器已经在新的 64 核
Debian 12 主机上完成构建，并通过了使用真实 issue queue/ROB/writeback
路径的 Spike-vs-RTL Difftest 冒烟测试。

最终构建和运行结果：

| 项目 | 结果 |
|---|---|
| 配置 | `ZttDifftestConfig`，1 核，`WITH_CHISELDB=0` |
| `SimTop.fir` | 约 1.4 GiB |
| 生成的 SystemVerilog | 2181 个文件 |
| Verilator 生成的 C++ | 7827 个文件 |
| 生成的 emulator | 约 143 MiB |
| 仿真运行 | `-C 5000`，退出码 0 |
| Difftest | 首个指令提交后启用，全程无 mstatus/mstatus.SD 或状态不匹配 |
| 运行统计 | `instrCnt = 620`，`cycleCnt = 5000`，host time 约 51 秒 |

冒烟程序执行 `ame.acquire`、`msettyp`、`ame.release`，随后写 `tohost` 并进入
循环。本次运行在 `pc = 0x80000030` 处到达周期上限而正常退出，尚未依赖
`tohost` 触发主机退出。

## 1. 构建环境

本次主机为 `wuwei-debian-01`（Debian 12，64 核，约 1 TiB 内存）。
系统自带的 RISC-V/CMake/Ninja 工具和环境之外的依赖放在 `~/tools`：

- Temurin JDK 21；
- Mill 0.12.3；
- firtool 1.62.1；
- 从源码构建的 Verilator 5.048（主机 glibc 2.36，不能直接运行本地
  glibc 2.38 的 Verilator）；
- conda GCC 13，用于支持 AME_spike 的 `__bf16` 类型；
- Boost 头文件和库；
- DTC 1.7。

环境脚本为 `~/tools/xsai-env.sh`。由于系统没有 `sqlite3.h`，ChiselDB
保持关闭。

## 2. 构建全核仿真器

在已经设置好 Mill、firtool、JDK 和 Verilator 的 XiangShan 环境中：

```bash
source ~/tools/xsai-env.sh
export NO_XSDEV_IMAGE=1 WITH_CHISELDB=0
cd ~/xsai-ztt

make emu CONFIG=ZttDifftestConfig NUM_CORES=1 WITH_CHISELDB=0 \
  EMU_OPTIMIZE=-O2 OPT_FAST=-O2 \
  VERILATOR=$HOME/tools/verilator-j64 RTL_SUFFIX=sv \
  TIME_CMD= JVM_XMX=64G -j64
```

`NO_XSDEV_IMAGE=1` 避免开发容器镜像依赖，`WITH_CHISELDB=0` 避免缺少
SQLite 头文件时的 ChiselDB C++ 编译。`TIME_CMD=` 为空适用于没有 GNU
`time` 命令的最小环境。

本次最终构建使用了等价的二阶段方式：先让 `make emu-mk` 以 `-O0` 生成
Verilator C++（生成速度和资源占用更可控），再重新编译 C++ 为 `-O2`：

```bash
source ~/tools/xsai-env.sh
export NO_XSDEV_IMAGE=1 WITH_CHISELDB=0
cd ~/xsai-ztt

make emu-mk CONFIG=ZttDifftestConfig NUM_CORES=1 WITH_CHISELDB=0 \
  EMU_OPTIMIZE=-O0 VERILATOR=$HOME/tools/verilator-j64 RTL_SUFFIX=sv \
  TIME_CMD= JVM_XMX=64G -j64

make -C build/verilator-compile -f VSimTop.mk -B \
  OPT_FAST=-O2 OPT_SLOW=-O2 -j64
```

两种方式都生成 `build/verilator-compile/emu`；`build/emu` 符号链接到它。
当 Verilator C++ 生成阶段被中断时，可以保留 `build/rtl` 的 RTL 和
`build/verilator-compile/VSimTop.mk`，在确认 RTL 是最新版本后重新执行
C++ 编译步骤。

## 3. 编译 Ztt 冒烟负载

`docs/ztt/amespike-smoke.S` 设置 `mstatus.MS`，执行 `ame.acquire`、
`msettyp`、`ame.release`，并写 `tohost`。Ztt 指令使用 `.word` 编码，
因此可以按普通 RV64GC 工具链汇编：

```bash
cd ~/xsai-ztt
$RISCV_GCC -nostdlib -static -no-pie -march=rv64imafdc -mabi=lp64d \
  -T docs/ztt/amespike-smoke.ld \
  -o build/ztt-smoke.elf docs/ztt/amespike-smoke.S
```

## 4. 启动与 Difftest

AME_spike 参考库由 conda GCC 13 构建；运行时需要把它对应的 GCC 运行库
加入 `LD_LIBRARY_PATH`，否则加载 `riscv64-spike-so` 会缺少
`libgcc_s.so.1` 的 GCC 13 符号版本：

```bash
cd ~/xsai-ztt
export LD_LIBRARY_PATH=$HOME/tools/gcc13/lib:$HOME/.local/lib

./build/emu -i build/ztt-smoke.elf \
  --diff=$HOME/ame-spike/difftest/build/riscv64-spike-so \
  -C 5000 -b 0 -e 0
```

本次关键输出：

```text
The first instruction of core 0 has commited. Difftest enabled.
Core 0: EXCEEDING CYCLE/INSTR LIMIT at pc = 0x80000030
Core-0 instrCnt = 620, cycleCnt = 5,000, IPC = 0.124000
Core 0: Host time spent: 51,147ms
```

退出码为 0。该运行经过 XSAI 的取指、译码、issue queue、ExeUnit、ROB
提交和 CSR 更新路径；参考模型为 AME_spike v2 Difftest 适配器。

`docs/ztt/run-full-core.sh` 也封装了 ELF 汇编和启动入口，可用
`XSAI_ROOT`、`AME_SPIKE_ROOT`、`RISCV_GCC` 和 `MAX_CYCLES` 覆盖默认值。

## 5. 本次全核路径中修正的问题

- `ZttMemEngine` 在非阻塞 TLB 请求下始终保持 `resp.ready = true`，避免
  `TLBNonBlock` 因空闲时 ready 为低而断言。
- AME_spike 的 `set_regs_v2` 在加载 FP/vector 状态时临时打开
  `FS`/`VS`，加载完成后恢复 DUT 原本的 `mstatus`/`sstatus`/`vsstatus`，
  避免 `FS`/`VS` 关闭时触发 Spike 的 dirty 断言。
- AME_spike 的 `htif_t` 向量构造路径直接使用 `targs`，避开与 XSAI
  `getopt` 全局状态冲突后 `getopt_long` 的空字符串失败。
- XSAI 只对真正修改 Ztt 状态的操作设置 `mstatus.MS` Dirty；
  `ame.acquire`、`ame.release` 等只读/状态边界操作单独处理。
- `ame.acquire` 新获取和 `ame.release` 释放所有者时，由 Ztt
  `msInit` 产生动作，经 `ExeUnit` → ROB 动态提交位 → CSR 将
  `mstatus.MS`（以及虚拟模式下的 `vsstatus.MS`）置回 Initial；只有
  真正写状态的操作才置 Dirty。该路径在本次冒烟测试中得到验证。

## 6. 当前仍未覆盖的范围

- 最初的冒烟运行只覆盖一个核心上的短 ELF；后续新增的 int32 内存/GEMM、
  各指令扫频、内存布局和异常测试见第 7 节，已覆盖全部 138 条编码，但尚无
  单次串联全部指令的长负载，也尚未运行 FP32 GEMM、多核启动、内核或
  OpenBLAS/llama.cpp 等大负载；
- 全核 PMP/PMA、TLB 异常和访存异常路径仍主要依靠模块级测试，尚未
  在本次全核冒烟中逐项覆盖；Ztt 错位访存的 mtval 路径和“持有所有权时
  禁止清 mstatus.MS”的规则仍未接入；
- ZTT v0.6 将 `AME_NUM_M_REGS` 定义为取值 16 或 32 的实现参数；本实现
  （implementation-plan/`ZttParams`）选择 16，当前全核参考 AME_spike 使用
  32，属于参考配置不匹配，导致 M16-M31 及 M 索引越界无法做等价 Difftest。
  `ZttIndexBoundaryIntegrationTest` 已在 ZttFU 级覆盖 XSAI 的 M16/Acc4 非法
  索引；全核 M 边界需构建 16 个 M 寄存器的匹配参考；
- AME_spike 的 Ztt M/Acc 内部寄存器状态不在标准 `ref_state_t` 中；
  可选 `ref_ame_replay_state_*` 接口已实现，但尚未在真实全核 replay
  流程中使用；
- AME_spike 仍不执行 Sdtrig 触发行为，trigger CSR 只在 v2 适配层中
  通过影子状态保持 ABI 往返；
- 本次通过 `-C` 周期上限结束，`tohost` 的主机退出语义尚未验证；
- 串行化 Ztt 派发策略下的全核吞吐和性能尚未测量。

## 7. 后续验证更新（2026-12-29）

在原冒烟基础上，后续补充了 int32 Ztt 访存、int32 4x4 GEMM 全核用例，以及
整数 1D 指令扫频、M 目的寄存器整数指令扫频、Acc/2D/packed 指令扫频、
FP32 frint/scale 指令扫频、FP32 trans/derived 特值扫频、管理/所有权状态
测试、内存布局测试、异常/边界状态测试和 move 字段测试；完整结果、复现
用例与资源需求记录在
[full-core-memory-validation.md](full-core-memory-validation.md)、
[full-core-instruction-sweep.md](full-core-instruction-sweep.md)、
[full-core-exceptions.md](full-core-exceptions.md) 和
[full-core-performance.md](full-core-performance.md)。要点：

- `ztt-mem-load-i32.elf`、`ztt-mem-roundtrip-i32.elf`、带 `cbo.inval`
  的 `ztt-mem-store-i32-cbo.elf`、单轮 `ztt-gemm-i32-one.elf` 和 4 轮
  `ztt-gemm-i32-four.elf` 均在 Difftest 下通过；单轮/4 轮 GEMM 分别使用
  `-C 12000`/`-C 40000`，约 109 s/391 s host time。
- 新增 51 条整数 1D 算术/位运算/比较指令扫频、30 条 M 目的寄存器整数指令
  扫频、11 条 Acc/2D/packed 指令扫频、10 条 FP32 frint/scale 指令扫频、
  12 条 FP32 trans/derived 特值扫频和 8 条 debug move 字段测试，均在
  重建后的全核模型中通过；五个扫频配置的 checksum 分别为
  `0x4ea80bee2ae5a12f`、`0x972454d66da36275`、`0xcc6ed6d889d4c035`、
  `0xbc78cf1704018f01` 和 `0x0da335032b302680`。第一批用例发现了
  `mmove*.m.x`/`mmove*.x.m` 的源字段顺序错误并已修复，细节见
  [full-core-instruction-sweep.md](full-core-instruction-sweep.md)。
- 新增 `ztt-mgmt-state.elf`，分支自检 acquire/release、6 个管理指令、
  ownership/type CSRs 和状态转换；它发现并修复了 Ztt CSR 读操作误置
  `mstatus.MS` Dirty 的问题，并修正了 CSR 写语义。重建模型后该测试和
  之前全部全核用例均通过。
- 新增 `ztt-mem-layouts.elf`，覆盖 `mls/mss` 的 `1r/rm/cm/st/tst` 10 条
  内存指令：load 检查 M0 全部 16 个元素，store 在 `cbo.inval` 后标量检查
  全部期望数据字（包括 strided gap sentinel）。该测试在带 `_zicbom` 的
  AME_spike 和全核 Difftest 上均通过。至此 138/138 条 Ztt 编码均有至少
  一个有效的全核读值/自检用例；是否有一个单次串联全部指令的长负载仍属
  后续工作。
- 新增 `ztt-exceptions.elf`，用检查 `mcause`/`mepc` 的 trap handler 覆盖
  10 个预期非法 trap（无所有权 Ztt/状态 CSR、MS off、只读 CSR 的
  CSRRW/CSRRS/CSRRC/立即数写形式、Acc4 越界），并检查 M15/Acc3 合法边界和
  unsupported-tuple UN。它发现
  并修复了执行单元非法指令的 `mtval` 为 0 的问题（NewCSR 在
  `TrapInstMod` 无记录时回退到 ROB trap 指令）；重建后全部 16 个全核用例
  通过。错位 Ztt 访存（mtval 路径缺失）、M 索引越界（草案允许 16/32，
  实现选择 16 而当前参考为 32）和 owned 时清 MS 的合法性规则仍未覆盖，详见
  [full-core-exceptions.md](full-core-exceptions.md)。
- 16 轮 int32 4x4 GEMM 已在全核模型上通过：`-C 180000`，RC 0，pc
  `0x800000d8`（`pass_loop`），`instrCnt=58737`，host 1809.8 s（约 30.2
  分钟）；吞吐、硬件条件和最小资源评估见
  [full-core-performance.md](full-core-performance.md)。
- Ztt store 能被 Ztt load 路径看到，但预热过的标量 L1D 行会保留旧值；
  `ztt-mem-store-i32-scalar.S` 是未做 cache maintenance 的失败控制用例。
  当前 Ztt 内存路径仍是 `uncache_xbar` 的非缓存 L2 路径，尚未与标量
  L1D 保持一致。
- 当前 `ZttMem` 类型化访存只支持 int32，XSAI 的 2D/多数 1D Ztt 算术也
  只在 int32 路径上验证；FP32 sgemm/OpenBLAS/llama 不能直接作为 XSAI
  全核用例运行。软件报告中 QEMU AME 的 FP32 结果不等同于 RTL 全核结果。
- 构建方面，`VSimTop_MEFreeList__0.cpp` 以 `-O2` 编译时会在高位寄存器
  写回时误报 `intFreeList` 断言；当前 `build/emu` 将该生成对象以 `-O1`
  编译，`ztt-high-read.S` 是该问题的控制用例。该问题需要固化为构建变通
  或简化/重构生成代码，详见新文档。
- 当前单核全核仿真约 100 cycles/s；16 轮 int32 GEMM 已在 AME_spike 和
  全核 Difftest 上通过（全核约 30.2 分钟）。运行 kernel/OpenBLAS/llama
  或更大负载需要 FPGA/更快的周期级仿真或 Ztt 快速功能参考模型，详见
  [full-core-performance.md](full-core-performance.md)。
