# Ztt 全核性能、依赖与最小资源评估

日期：2026-12-29

本文汇总 `ZttDifftestConfig` 单核全核模型当前的构建/运行依赖、实测性能、
瓶颈和最小资源需求。构建与运行入口见 [full-core-sim.md](full-core-sim.md)，
功能验证结果见 [final-status.md](final-status.md)。

## 1. 结论

- 当前 64 vCPU / 1 TiB 内存的 Debian 12 主机可以运行全部已有测试，并已
  完成 16 轮 int32 4x4 GEMM 的全核 Difftest；该单线程仿真约为
  **100 cycles/s**，16 轮 GEMM 在 `-C 180000` 下耗时约 **30.2 分钟**。
- 现有主机足以满足当前 1 核、短负载的验证需求，**无需追加计算资源**。
- 尚未闭合的是异常/状态路径：Ztt 错位访存 `mtval` 和 owned 状态清 MS
  规则尚未接入。这两类问题需要 RTL 代码改动，而不是更多 CPU。
- 若要运行 OpenBLAS/llama.cpp、内核或更长的真实软件负载，当前约
  100 cycles/s 的速度不够：1e8 个周期约需 11.6 天，1e9 个周期约需
  116 天。此时最小可行方向是 FPGA/硬件仿真器或更快的周期级仿真器；
  单纯增加 x86 核数不能加速单线程全核运行。

## 2. 主机与工具链

- 主机：`wuwei-debian-01`，Debian 12，64 个逻辑 CPU（AMD EPYC 7713
  虚拟核），1 TiB 内存，约 4 TiB `/home` 磁盘（其中约 2.2 TiB 可用）。
- 构建依赖：Temurin JDK 21、Mill 0.12.3、firtool 1.62.1、Verilator 5.048、
  GCC 13 运行库、RISC-V GNU 工具链；匹配 ZttDifftestConfig 的 16-M 参考
  位于 `~/ame-spike-m16`，Difftest 库为
  `~/ame-spike-m16/difftest/build/riscv64-spike-so`。原 `~/ame-spike`
  仍为 32-M 参考。
- 全核模型：1.4 GiB `SimTop.fir`、2181 个 SystemVerilog 文件、7827 个
  Verilator C++ 文件、约 143 MiB 的 `build/verilator-compile/emu`。构建
  使用 `-j64`，Chisel 阶段 `JVM_XMX=56G`。
- 仿真运行依赖 `LD_LIBRARY_PATH=$HOME/tools/gcc13/lib:$HOME/.local/lib`。
  Verilator 生成物中的 `VSimTop_MEFreeList__0.cpp` 仍需 `-O1` 编译变通，
  否则高位寄存器写回触发 `intFreeList` 断言；`ztt-high-read.S` 是控制
  用例。

## 3. 实测性能

单次运行（`-C` 周期上限结束；由于通过周期上限退出，host time 与 `-C`
近似线性）：

| 负载 | `-C` | host time | 平均吞吐 | `instrCnt` |
|---|---:|---:|---:|---:|
| acquire/msettyp/release 冒烟 | 5000 | 51.1 s | 约 97.8 cycles/s | 620 |
| 1 轮 int32 GEMM | 12000 | 109.0 s | 约 110.1 cycles/s | 2241 |
| 4 轮 int32 GEMM | 40000 | 390.8 s | 约 102.4 cycles/s | 10729 |
| 12-trap 异常用例 | 12000 | 124.2 s | 约 96.6 cycles/s | 3638 |
| 16 轮 int32 GEMM | 180000 | 1809.8 s | 约 99.5 cycles/s | 58737 |

注：16 轮 GEMM 和 1/4 轮 GEMM 只使用 M0-M3，表中这些长跑结果在较早的
32-M 参考下获得；M=16 参考对 M0-M15 语义等价。新增 M16/M31 边界用例和
16 个常规全核回归使用 M=16 参考。

- 16 轮 GEMM 结果：RC 0，pc `0x800000d8`（`pass_loop`），`instrCnt=58737`，
  IPC 0.326317；每轮 4 条 16-beat 的 Ztt 访存，共约 1024 个 element
  transaction。
- 16 个全核用例可在 64 核主机上并行回归；单个用例通常 2-7 分钟，
  16 轮 GEMM 为单独约 30 分钟的长用例。
- 当前全核模型以 `-C` 周期上限结束，不依赖 `tohost` 退出；host time
  主要由仿真周期数决定，不等同于测试程序实际完成的周期数。

## 4. 最小资源需求与请求

1. **当前 1 核验证：使用现有主机即可。** 当前主机、磁盘和内存满足全部
   已有回归及 16 轮 GEMM；不需要 GPU、FPGA 或额外节点。若需压缩并行
   回归时间，可使用更多 CPU 核；单次回归仍受单线程仿真速度限制。
2. **M 边界一致性（软件依赖，已补齐）：** ZTT v0.6 规定
   `AME_NUM_M_REGS` 是实现参数，合法值为 16 或 32（`state.adoc` §3.1.1、
   `parameters.adoc` §4.3）；16 时 M16-M31 必须非法，两种配置不保证
   二进制兼容。XSAI 的 implementation-plan 和 `ZttParams.numM` 选择 16；
   已构建匹配的 16-M 参考 `~/ame-spike-m16/difftest/build/riscv64-spike-so`
   并用它通过 M16/M31 越界、M15 合法边界和全部 16 个常规全核用例。
   原 `~/ame-spike` 参考仍为 32-M，仅适用于 M0–M15。
3. **更大规模真实软件负载（硬件/仿真器资源）：** 若要在 RTL 全核上运行
   内核、OpenBLAS 或 llama.cpp，建议提供 FPGA/硬件仿真器，或一个比当前
   `emu` 快至少两个数量级的周期级仿真器；否则应把这些负载放到
   功能级模型（Spike/QEMU）上运行，RTL 全核保留短指令/异常/内存用例。
4. **多核全核验证：** 当前 `NUM_CORES=1`；多核会同时增加构建规模和仿真
   时间，需要另行评估核数/内存与并行回归资源，暂未运行。

## 5. M=16 参考构建记录

已从原有 `~/ame-spike` 复制一份到 `~/ame-spike-m16`，不修改原参考：

```bash
cp -a ~/ame-spike ~/ame-spike-m16
rm -rf ~/ame-spike-m16/difftest/build
sed -i 's/kNumMRegisters = 32;/kNumMRegisters = 16;/' \
  ~/ame-spike-m16/riscv/ztt_config.h
export PATH=$HOME/tools/gcc13/bin:$HOME/tools/bin:$HOME/tools:$PATH
export CPLUS_INCLUDE_PATH=$HOME/tools/boost-prefix/usr/include:$HOME/.local/include
export C_INCLUDE_PATH=$HOME/tools/boost-prefix/usr/include:$HOME/.local/include
export LIBRARY_PATH=$HOME/.local/lib
cd ~/ame-spike-m16/difftest
make CPU=XIANGSHAN CC=x86_64-conda-linux-gnu-gcc \
  CXX=x86_64-conda-linux-gnu-g++ -j64
```

生成的可用于 `ZttDifftestConfig` 的参考库为：

```text
~/ame-spike-m16/difftest/build/riscv64-spike-so
```

构建时 `dtc` 需要留在 `PATH`，Boost multiprecision 头文件来自
`~/tools/boost-prefix/usr/include`。原 `~/ame-spike` 参考仍为
`kNumMRegisters=32`，保留作对照。全核回归统一使用 M=16 参考：

```bash
./build/emu -i build/ztt-exceptions.elf \
  --diff=$HOME/ame-spike-m16/difftest/build/riscv64-spike-so -C 12000
```
