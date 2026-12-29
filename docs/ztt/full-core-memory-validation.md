# Ztt 全核内存路径与 int32 GEMM 验证结果

日期：2026-12-29

本文记录 `ZttDifftestConfig` 全核模型上对 Ztt 内存路径的第一批功能用例，
以及由此确认的两个阻塞性问题：Ztt 内存写与标量 L1D 不一致，以及当前
XSAI 实现只支持 int32 类型化访存和 2D 算术，FP32 sgemm/OpenBLAS/llama
无法直接运行。所有结果均为单核、Spike-vs-RTL Difftest 开启下的实测结果。

## 1. 运行环境与已知构建变通

- 模型：`ZttDifftestConfig`，`NUM_CORES=1`，`WITH_CHISELDB=0`。
- 运行：`./build/emu -i <elf> --diff=$HOME/ame-spike-m16/difftest/build/riscv64-spike-so -C <cycles> -b 0 -e 0`。
- 当前 `build/emu` 中有一个生成对象用下面的 `-O1` 变通编译，其余对象仍为
  `-O2`。详细问题与证据见第 4 节。
- 测试源码以 `.S` 内联 Ztt 编码，不需要 C 函数调用或主机 FPU；链接脚本为
  `docs/ztt/software/ztt-baremetal.ld`。汇编命令：

```bash
$RISCV_GCC -nostdlib -static -no-pie -march=rv64imafd -mabi=lp64d \
  -T docs/ztt/software/ztt-baremetal.ld -Wl,--build-id=none \
  -o build/<name>.elf docs/ztt/software/<name>.S
```

`tohost` 写操作不会终止 Verilator 模型；这些自检程序通过到达
`pass_loop` 且没有 Difftest abort 来判定通过。仅看退出码不够，因此下表的
`pc` 和 `instrCnt` 是从运行日志中核对的结果。本文件历史结果使用的是 32-M
AME_spike 参考；表内用例只使用 M0–M15，和当前 16-M 参考等价。当前
`ZttDifftestConfig` 回归使用 `~/ame-spike-m16` 参考。

## 2. 通过的用例

| 用例 | 源码 | 结果 | 关键输出 |
|---|---|---|---|
| Ztt int32 load + GPR move | `docs/ztt/software/ztt-mem-load-i32.S` | 通过 | `-C 8000`，RC 0，pc `0x80000058`，`instrCnt=1688`，host 75.8 s |
| Ztt int32 store -> Ztt load | `docs/ztt/software/ztt-mem-roundtrip-i32.S` | 通过 | `-C 8000`，RC 0，pc `0x8000005c`，`instrCnt=1126`，host 72.3 s |
| 预热 L1D + Ztt store + `cbo.inval` + 标量 load | `docs/ztt/software/ztt-mem-store-i32-cbo.S` | 通过 | `-C 8000`，RC 0，pc `0x80000060`，`instrCnt=1432`，host 102.3 s |
| 单次 int32 4x4 GEMM（C=A*B） | `docs/ztt/software/ztt-gemm-i32-one.S` | 通过 | `-C 12000`，RC 0，pc `0x800000d8`（`pass_loop`），`instrCnt=2241`，host 109.0 s |
| 4 轮 int32 4x4 GEMM（C=4*A*B） | `docs/ztt/software/ztt-gemm-i32-four.S` | 通过 | `-C 40000`，RC 0，pc `0x800000d8`（`pass_loop`），`instrCnt=10729`，host 390.8 s |
| 16 轮 int32 4x4 GEMM（C=16*A*B） | `docs/ztt/software/ztt-gemm-i32-inline.S` | 通过 | `-C 180000`，RC 0，pc `0x800000d8`（`pass_loop`），`instrCnt=58737`，host 1809.8 s |
| 高寄存器写回/读取控制 | `docs/ztt/software/ztt-high-read.S` | 通过 | `-C 8000`，RC 0，pc `0x80000038`，`instrCnt=2128`，host 84.1 s |

补充结果：

- 16 次迭代的 int32 GEMM（`docs/ztt/software/ztt-gemm-i32-inline.S`，每轮
  4 条 16-beat 的 Ztt 访存，共约 1024 个 element transaction）在
  `ame-spike` 和全核 Difftest 上均通过；全核结果见上表，耗时约 30.2 分钟。
  全核性能与资源评估见 [full-core-performance.md](full-core-performance.md)。
- Ztt int32 load 用例通过 `mls.rm` + `mmove32.x.m` 验证了 M 寄存器数据回到
  GPR；Ztt store -> Ztt load 用例通过同一 Ztt 外部路径验证了写后读。
- 对 Ztt store 的 TL 事务做过一次本地调试插桩：16 个 beat 都是
  `PutPartialData`，地址为 `0x80000080..0x800000bc`，mask 为 `0xf`/`0xf0`，
  数据为 0，DTLB 转换结果与虚拟地址一致。该插桩没有提交，仅用于定位。

## 3. 已确认的限制

### 3.1 Ztt 内存路径未与标量 L1D 保持一致

`docs/ztt/software/ztt-mem-store-i32-scalar.S` 是相反的控制用例：先把目标行
预热进 L1D，再用 `mss.rm` 经 Ztt 写零，最后直接做标量 load。实测结果：

```text
s0 different at pc = ..., right = 0x0000000000000000, wrong = 0xffffffffdeadbeef
ABORT，instrCnt = 23, cycleCnt = 3867
```

即 Ztt 写已经由 Ztt 自己的 load 路径看到（roundtrip 用例通过），但标量
L1D 仍返回旧数据。加上 `cbo.inval` 后同一时序的 cbo 用例通过。

结论：

- 当前 Ztt 内存路径走的是 `uncache_xbar` 的 L2 非缓存端口，没有失效/更新
  标量 L1D；它内部（TL、DTLB、Ztt store -> Ztt load）是正确的，但与普通
  标量访存不连贯。
- 当前可用的软件变通是：Ztt 写之后对标量将要读取的 cache line 做
  `cbo.inval`/相应 cache maintenance；Ztt load 之前如果该行在 L1D 中为
  dirty，则还需要 clean/flush。`ztt-gemm-i32-one.S`/`-inline.S` 对 C 行做了
  这一处理。
- 长期修复应把 Ztt 访问接入 L1D/LSU 的数据路径，或在 uncached path 上实现
  与 L1D 的一致性协议；这不是一个纯测试改动。

### 3.2 FP32 还未进入 XSAI 的 Ztt 数据类型支持

- `ZttMem` 的第一版只支持 int32 类型化的 `mls.*`/`mss.*`；`mls.rm`/`mss.rm`
  遇到 FP32 会置 `UN` 而不访问内存。
- XSAI 的 `ZttExec` 也把 2D 矩阵乘和多数 1D 算术限制为 int32；当前 FP32
  支持集中在 `mfrint*`、`mldexp*`/`mrdexp*`、类型字段和打包等路径。
- 因此 `docs/ztt/software/ztt-sgemm-inline.S` 这个 FP32 4x4 sgemm 在全核上
  预期失败；它保留为缺少 FP32 支持的可复现用例。软件报告中的 FP32 sgemm、
  OpenBLAS、llama.cpp 结果都是在 QEMU AME 参考模型上得到的，不能直接等同于
  XSAI RTL 全核结果。
- 要把 OpenBLAS/llama 的 FP32 路径真正放进 XSAI 全核，需要实现 FP32 类型化
  访存和 FP32 2D 算术（以及后续的转换/兼容语义）。这是一个功能实现项，
  不是再加几个 Difftest 用例就能完成的。

### 3.3 全核仿真速度

当前模型约 100 cycles/s（本机，单核 Verilator）。1 轮 int32 GEMM 约
109 s；4 轮版本约 391 s（6.5 分钟）；16 轮版本实测 1809.8 s（约 30.2
分钟），适合作为长周期冒烟，但不足以支撑日常回归。更多主机核心可以
并行跑多个用例，但不能缩短单个用例的墙钟时间。

若还要运行 OpenBLAS/llama 或更大软件负载，需要的资源/条件：

- 更快的周期级仿真（FPGA、硬件仿真器或更高速的单线程仿真主机/精简
  配置），用于 kernel/OpenBLAS/llama 的全核级 Difftest；
- 或一个支持 Ztt 的快速功能参考模型（NEMU/QEMU 方向），用于软件语义和更
  大负载的验证。注意 QEMU AME 目前只覆盖软件侧，不能替代 XSAI RTL 全核。

## 4. 已知构建问题：-O2 误编译 free-list 调试检查

在 `VSimTop_MEFreeList__0.cpp` 以 `-O2` 编译时，只要架构上写回
`x16-x31` 中的寄存器，模型就会在
`MEFreeList.sv:1158` 触发错误断言：

```text
Assertion failed at .../MEFreeList.sv:1158.
intFreeList: Integer physical register should be in either arch RAT or arch free list
```

调试插桩显示，触发时高位 RAT 表项实际存在，而调试统计得到的计数与
RAT 内容矛盾；将该生成对象改为 `-O1` 或 `-O0` 编译后同一程序通过。
`docs/ztt/software/ztt-high-read.S` 就是最小的高寄存器控制用例；当前
`build/emu` 中使用的 `-O1` 对象使该用例通过。这是生成代码/工具链的构建
问题，不是 Ztt 指令语义或 Amestate 问题，也不应通过关闭相关断言来掩盖。

建议后续把该变通固化到可复现的构建脚本中，或简化/重构这个调试计数
表达式，避免依赖特定 GCC 优化级别。当前文档中的全核结果均在使用该变通
的 `build/emu` 上得到。

## 5. 未完成项与建议

- 138 条 Ztt 编码的全核 bare-metal 自检/读值覆盖、管理/内存布局/异常
  用例和 16 轮 GEMM 已由后续提交完成；详见
  [full-core-instruction-sweep.md](full-core-instruction-sweep.md)、
  [full-core-exceptions.md](full-core-exceptions.md) 和
  [full-core-performance.md](full-core-performance.md)。
- 尚未完成全核 PMP/PMA fault、异常注入；Ztt 错位访存的 `mtval` 路径、
  owned 状态清 `mstatus.MS` 规则仍未闭合。M 索引边界已用 16-M 辅助参考
  补齐（M16/M31 越界、M15 合法）；现有 PMP/DTLB/异常覆盖主要是模块/
  引擎/ExeUnit 级测试。
- 需要用户/项目决定是否投入实现：（a）Ztt 内存与 L1D 的一致性接入；
  （b）XSAI 的 FP32 类型化访存和 FP32 2D 算术；（c）是否有可用的 FPGA/
  更高速全核仿真资源。
