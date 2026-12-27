---
title: "OpenBLAS 与 llama.cpp 的 AME Ztt v0.6 适配"
subtitle: "原型移植报告"
lang: zh-CN
date: "2026-12-27"
toc-title: "目录"
---

# 1. 摘要

本报告记录将 AME Ztt v0.6 的 4x4 FP32 矩阵乘能力接入
OpenBLAS 和 llama.cpp 的软件层工作。两者都使用同一个 Ztt
4x4 FP32 microkernel，并分别在各自的矩阵乘入口增加了可选的 Ztt 路径：

- OpenBLAS：`cblas_sgemm` 的单精度路径，覆盖 CBLAS 的 row/col-major、
  transpose、alpha/beta 语义；
- llama.cpp/ggml：`ggml_compute_forward_mul_mat` 的 FP32 二维、
  单线程、连续内存路径。

这是**原型级功能移植**，不是完整的性能优化版本。当前实现优先验证
数据布局、指令调用、类型设置、异常无关的正确性，以及 Ztt 路径在
硬件/模拟器上是否真的执行。完整类型支持、全线程支持、量化 kernel
和全模型推理性能还不在这份报告的完成范围内。

## 1.1 交付结果

| 项目 | 结果 |
|---|---|
| Ztt microkernel | 4x4 FP32 `C += A * B`，通过 QEMU AME 验证 |
| 通用 Ztt sgemm 包装 | CBLAS 风格 order/transpose/alpha/beta，8400 个大小/布局/标量组合 |
| OpenBLAS Ztt CBLAS sgemm | 8400 个组合，0 failure；未开启 Ztt 的 QEMU 下触发 illegal instruction |
| llama.cpp ggml FP32 mul_mat | 2D 单线程 199/199 通过；全部 F32 MUL_MAT 521/521 通过 |
| 复现材料 | 源补丁、独立测试、构建命令和本报告 |

# 2. 软件源与工具链

## 2.1 下载的开源仓库

本工作从 GitHub codeload 下载并解压了两个仓库的当前开发分支：

| 仓库 | 分支/提交 | 版本信息 |
|---|---|---|
| `OpenMathLib/OpenBLAS` | `develop`, commit `72195b1b288d3ec8fad0caa6d970bdbf16d549a4` | 0.3.34.dev |
| `ggml-org/llama.cpp` | `master`, commit `a7309679fed956cbe27856a5e013835b8c658db5` | llama.cpp 1.2.0-dev, ggml 1.3.0 |

下载文件：

- `OpenBLAS.tar.gz` SHA-256：
  `18274656bd7a3248919f665e86ec19504367f5a68d5fd2608d79c6945a843370`
- `llama.cpp.tar.gz` SHA-256：
  `8571294573368625ca1bf7918edb6918d9f3cea8fe0a561422870726bef4dc33`

源码位于：

```text
xiangshan-ame/sources/OpenBLAS
xiangshan-ame/sources/llama.cpp
```

## 2.2 编译和运行环境

| 组件 | 版本 |
|---|---|
| RuyiSDK 包管理器 | 0.55.0 |
| RISC-V Linux GCC/G++ | `gnu-upstream 0.20260201.0`, GCC 15.2.0 |
| QEMU AME | `qemu-user-riscv-ame 11.1.0-ruyi.20261016` |
| 目标 ABI | RV64, LP64D |
| Ztt 实现 | QEMU AME v0.6 |

QEMU 用户态默认的 Ztt 几何是 `N=128`, `UDS=64`, `M=32`, `Acc=16`。
本次移植的 microkernel 和测试使用与 XSAI 原型一致的较小配置：

```text
N=4, UDS=32, M=16, Acc=4, FP32
```

因此完整 QEMU 命令必须显式给出：

```bash
QEMU_CPU='rv64,v=true,zfh=true,zvfh=true,zicbop=true,zihintpause=true,x-ztt=true,amenlen=4,ameudsz=32,ame-num-mregs=16,ame-num-accregs=4'
```

其中 `amenlen`、`ameudsz`、`ame-num-mregs`、`ame-num-accregs` 是 QEMU
CPU 属性。QEMU 用户态会使能 AME 执行所需的 `mstatus.MS`；真实操作系统
仍需负责 MS 状态预置和 AME 上下文保存/恢复。

# 3. Ztt 实现

## 3.1 4x4 FP32 microkernel

microkernel 计算：

```text
C[4x4] += A[4x4] * B[4x4]
```

其中 A、B、C 是行主序、连续的 FP32 4x4 块。它使用 M0、M1、M3 保存输入
块，M2 保存结果，Acc0 做累加，执行序列等价于：

1. `ame.acquire` 获取 AME 后端；
2. 用 FP32 描述符对 M0、M1、M2、M3 和 Acc0 设置类型；
3. `mls.rm` 把 A、B、C 行主序装入 M0、M1、M3；
4. `mmov.a.m` 把 C 装入 Acc0；
5. `mmulacc.2d` 执行 Acc0 += M0 * M1；
6. `mmov.m.a` 把 Acc0 写回 M2，再用 `mss.rm` 写出 C；
7. `ame.release` 释放 AME 后端。

指令字直接使用 Ztt v0.6 位域编码，不依赖汇编器认识 Ztt 助记符。
FP32 描述符为 `0x20300120`。使用的 M 寄存器为 M0-M3，因此要求实现
至少提供 4 个 M 寄存器和 1 个 Acc 寄存器；当前测试配置为 M=16、Acc=4。

## 3.2 通用包装

`ztt_sgemm_f32` 接受 CBLAS 风格的参数：

```text
C = alpha * op(A) * op(B) + beta * C
```

它按 4x4 输出块遍历，对每个 k 块把 A/B 的 4x4 块打包到连续的临时
row-major 数组，再调用 microkernel。支持：

- CBLAS row-major 和 column-major；
- `NoTrans` 和 `Trans`；
- 任意 `m`, `n`, `k`（超出 4 的边界用零填充）；
- `alpha`、`beta`，包括 `alpha == 0` 或 `k == 0` 的 BLAS 快捷路径。

打包和 4x4 分块是功能优先的实现，尚未做 OpenBLAS/ggml 级性能优化。
microkernel 每次调用都会执行 acquire/release 和类型设置；这是当前
最明显的优化机会。

# 4. OpenBLAS 适配

## 4.1 修改范围

新增：

- `interface/ztt_sgemm.h`：microkernel、通用包装和指令常量。

修改：

- `interface/gemm.c`：在 `cblas_sgemm` 参数校验完成后，当
  `ZTT_GEMM`、RISC-V、CBLAS、单精度、实数构建条件满足时，调用
  `ztt_sgemm_f32` 并返回；
- `Makefile.riscv64`：`ZTT=1` 时给 `CCOMMON_OPT` 增加
  `-DZTT_GEMM`。

补丁位于：

```text
docs/ztt/software/openblas-ztt.patch
```

## 4.2 构建与验证

以 `ZTT=1` 构建静态 BLAS：

```bash
cd xiangshan-ame/sources/OpenBLAS
make -j8 TARGET=RISCV64_GENERIC \
  CC=/path/to/riscv64-unknown-linux-gnu-gcc \
  HOSTCC=gcc NOFORTRAN=1 NO_LAPACK=1 NO_SHARED=1 \
  USE_OPENMP=0 USE_THREAD=0 ZTT=1
```

测试使用 `test_openblas_sgemm.c`，比较 8400 个
order/transpose/m/n/k/alpha/beta 组合与独立的 double 参考值：

```text
cases=8400 failures=0
```

在同样的二进制上使用 `-cpu rv64`（没有 `x-ztt`）运行时，结果以
`Illegal instruction` 结束，证明 8400 个测试路径确实进入了 Ztt
`cblas_sgemm` 分支，而不是回退到原有 OpenBLAS kernel。

当前 OpenBLAS 适配覆盖：

- `cblas_sgemm` 的实数单精度；
- CBLAS row/column-major 和 transpose；
- 任意 `m/n/k` 与 alpha/beta。

尚未覆盖：

- Fortran `sgemm_` 入口；
- `cblas_sgemm_batch` 等批量接口；
- double/complex/BF16 等数据类型；
- 性能调优和硬件周期测量。

# 5. llama.cpp / ggml 适配

## 5.1 修改范围

新增：

- `ggml/src/ggml-cpu/ztt_sgemm.h`：与 OpenBLAS 相同的 Ztt microkernel
  和通用包装。

修改：

- `ggml/CMakeLists.txt`：新增 `GGML_ZTT` 选项；
- `ggml/src/ggml-cpu/CMakeLists.txt`：`GGML_ZTT=ON` 时添加
  `GGML_ZTT` 编译定义；
- `ggml/src/ggml-cpu/ggml-cpu.c`：在
  `ggml_compute_forward_mul_mat` 中增加 Ztt 路径，条件满足时：
  - `src0`、`src1`、`dst` 都为 F32；
  - `src0`、`src1`、`dst` 都是二维（batch 维为 1）；
  - 内存布局为连续的 K×M、K×N、M×N；
  - 单线程（`params->nth == 1`）且不使用 reference；
  - 不是 Hadamard hint。

Ztt 路径把 ggml 的 `dst = src0^T * src1` 映射为
column-major、`TransA=Trans`、`TransB=NoTrans` 的
`ztt_sgemm_f32` 调用，然后照常执行 `mul_mat_scale`。

补丁位于：

```text
docs/ztt/software/llama-cpp-ztt.patch
```

## 5.2 构建与验证

构建：

```bash
cmake -S . -B build-rv64-ztt -G Ninja \
  -DCMAKE_SYSTEM_NAME=Linux -DCMAKE_SYSTEM_PROCESSOR=riscv64 \
  -DCMAKE_C_COMPILER=/path/to/riscv64-unknown-linux-gnu-gcc \
  -DCMAKE_CXX_COMPILER=/path/to/riscv64-unknown-linux-gnu-g++ \
  -DCMAKE_AR=/path/to/riscv64-unknown-linux-gnu-ar \
  -DCMAKE_RANLIB=/path/to/riscv64-unknown-linux-gnu-ranlib \
  -DGGML_NATIVE=OFF -DGGML_CPU=ON -DGGML_ZTT=ON \
  -DGGML_BACKEND_DL=OFF -DGGML_OPENMP=OFF -DBUILD_SHARED_LIBS=OFF \
  -DLLAMA_CURL=OFF -DLLAMA_BUILD_TESTS=ON \
  -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF
cmake --build build-rv64-ztt --target test-backend-ops -j8
```

`test-backend-ops` 默认会按宿主核数设置 CPU 后端线程数。为了确保
单线程 Ztt 路径被激活，测试时设置：

```bash
TEST_ARG_HARDWARE_CONCURRENCY=2
```

这会让测试框架把 CPU backend 线程数设为 1。二维、连续、F32 的过滤
测试：

```text
MUL_MAT(type_a=f32,type_b=f32,...,bs=[1,1],nr=[1,1],per=[0,1,2,3],...)
199/199 tests passed
```

同样条件下移除 `x-ztt` 后运行，测试以 `Illegal instruction` 结束，说明
这 199 个二维 F32 用例确实走了 Ztt 分支。关闭过滤、运行全部 F32
MUL_MAT 用例时为：

```text
521/521 tests passed
```

其中不满足二维/单线程条件的用例按原路径回退。

当前 llama.cpp 适配覆盖：

- `GGML_TYPE_F32` 的二维矩阵乘；
- `bs=[1,1]`、`nr=[1,1]`、连续布局；
- 单线程；
- backend 正确性测试。

尚未覆盖：

- F16、BF16、量化类型；
- 3D/4D batch 和广播；
- 多线程；
- 真实 LLM 全模型推理；
- 性能评估。

# 6. 复现命令摘要

将补丁应用到已下载的开源仓库：

```bash
cd xiangshan-ame/sources/OpenBLAS
patch -p1 < ../../xsai-ztt/docs/ztt/software/openblas-ztt.patch
cd ../llama.cpp
patch -p1 < ../../xsai-ztt/docs/ztt/software/llama-cpp-ztt.patch
```

按第 4、5 节构建。QEMU 运行 OpenBLAS 测试时为静态二进制，可直接：

```bash
qemu-riscv64 -cpu "$QEMU_CPU" /tmp/test_openblas_sgemm.elf
```

QEMU 运行 llama.cpp 构建的动态测试时需要指向 RuyiSDK sysroot，并在
目标环境中设置库搜索路径：

```bash
qemu-riscv64 \
  -L /path/to/gnu-upstream/riscv64-unknown-linux-gnu/sysroot \
  -E LD_LIBRARY_PATH=/lib:/usr/lib:/usr/lib64/lp64d \
  -cpu "$QEMU_CPU" \
  build-rv64-ztt/bin/test-backend-ops -b CPU -o MUL_MAT \
  -p 'type_a=f32,type_b=f32.*bs=\[1,1\],nr=\[1,1\]'
```

# 7. 结论与后续工作

这次工作证明了两点：

1. Ztt v0.6 的 4x4 FP32 矩阵乘在 QEMU AME 上可以正确完成
   CBLAS 风格的 GEMM，8400 个布局和标量组合全部通过；
2. OpenBLAS 和 llama.cpp 都加入了真实可执行的 Ztt 路径，而不是只
   放入未调用的示例代码；移除 Ztt 后分别触发 illegal instruction。

但要成为可用的生产级移植，还需要：

- 用更高效的寄存器/类型状态生命周期减少重复 acquire/release；
- 在 OpenBLAS 内实现更完整的 BLAS Level-3 内核和 Fortran 入口；
- 在 llama.cpp 增加 F16/BF16/量化、batch 维和多线程路径；
- 在目标硬件或周期级模拟器上评估性能，QEMU TCG 结果不能作为性能
  结论；
- 在真实操作系统上下文切换中保存/恢复 AME 状态；
- 进行上游许可证和代码审查。

本报告和补丁只代表当前已验证的原型范围。未覆盖的类型、线程模型和
完整 LLM 推理不能视为已经完成。
