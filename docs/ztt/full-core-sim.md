# XSAI 全核仿真构建与 Ztt 负载入口

日期：2026-12-27

## 当前状态

`ZttDifftestConfig` 和 `ZttDifftestTopElabTest` 已验证完整 `XSTop` 可以在
Difftest 打开时完成 elaboration。AME_spike 侧的基础 `ref_state_t` /
`difftest_init_v2` ABI 适配也已完成 ABI 往返测试。

全核构建本轮已经到达以下阶段：

1. `XiangShanSim` 的完整 elaboration 生成约 1.8 GB `SimTop.fir`；
2. 直接使用 firtool 将 FIR 转成 2248 个 SystemVerilog 文件，并生成/处理
   SRAM 宏；
3. 使用 Verilator 生成 7442 个 C++ 仿真文件；在 `--flatten --no-assert`
   优化下 C++ 模型约 1.6 GB；
4. C++ emulator 编译未完成：本环境在 10 分钟内只编译出 64 个对象文件，
   随后被外部终止，且缺少 `sqlite3.h`，因此 ChiselDB 需要关闭。PCH 已生成；
   在 PCH 之后再次进行 10 分钟编译时对象数仍为 64，进程停在
   `VSimTop_vm_classes_Slow_*.cpp` 并被外部终止。

因此下面记录的是**已准备的入口与当前构建断点**，尚不是通过验证的全核运行
结果。要完成构建，需要长时间运行的构建主机（本环境 600 秒命令限制和
8 核资源不足）或与 Ztt 配置匹配的预构建 emulator。

## 1. 构建全核仿真器

在设置好 Mill、RISC-V 工具链和 Verilator 的 XiangShan 环境中：

```bash
cd "$XSAI"
NO_XSDEV_IMAGE=1 NOOP_HOME="$XSAI" WITH_CHISELDB=0 \
  make emu CONFIG=ZttDifftestConfig NUM_CORES=1 -j8
```

`NO_XSDEV_IMAGE=1` 避免开发容器依赖，`WITH_CHISELDB=0` 避免在没有
`sqlite3.h` 的环境中编译 ChiselDB 相关 C++。

在当前环境中，完整 XSAI Verilog 生成可以超过 5 分钟；如果构建进程被
执行环境的超时终止，可以保留 `build/rtl/SimTop.fir`，使用 firtool 单独
完成降级，再生成 SRAM 宏，之后继续 Verilator C++ 生成和编译。

## 2. 编译 Ztt 冒烟负载

`docs/ztt/amespike-smoke.S` 设置 `mstatus.MS`，执行 `ame.acquire`、
`msettyp`、`ame.release`，并写 `tohost`。由于 Ztt 指令使用 `.word` 编码，
可以按普通 RV64GC 编译：

```bash
cd "$XSAI"
$RISCV_GCC -nostdlib -static -no-pie -march=rv64imafdc -mabi=lp64d \
  -T docs/ztt/amespike-smoke.ld \
  -o build/ztt-smoke.elf docs/ztt/amespike-smoke.S
```

## 3. 启动与 Difftest

```bash
cd "$XSAI"
./build/emu -b 0 -e 0 -C 200000 \
  --diff="$AME_SPIKE/difftest/build/riscv64-spike-so" \
  -i build/ztt-smoke.elf
```

或者使用封装入口脚本：

```bash
docs/ztt/run-full-core.sh --build
```

脚本默认使用 200000 个周期上限；`amespike-smoke.S` 以 `tohost` 结束，
因此本次运行依赖 `-C` 周期上限退出。当前尚未验证该路径的退出行为。

## 4. 仍未完成的验证

- 7442 个 Verilator C++ 文件的编译/链接和 `build/emu` 生成；
- 尚未执行 `build/emu` 启动；
- 尚未验证 XSAI `ZttDifftestConfig` 与 AME_spike v2 参考库的
  Spike-vs-RTL Difftest 结果；
- 尚未验证 `difftest_exec`、内存加载和异常路径；
- AME_spike 的 trigger/`sdtrig`、AME 矩阵 replay 和真实 issue/ROB
  路径仍不在当前验证范围内。

在完成上述验证前，不能把本入口描述为“全核启动已通过”。
