# Ztt 全核异常、边界和状态转换测试

日期：2026-12-29

本文记录在 `ZttDifftestConfig` 单核全核模型上新增的 bare-metal 异常/边界
自检，以及验证中发现的非法指令 `mtval` 问题。指令级 138 条覆盖见
[full-core-instruction-sweep.md](full-core-instruction-sweep.md)。

## 1. 用例与 trap handler

`docs/ztt/software/ztt-exceptions.S` 设置 `mtvec` 指向一个同步异常
handler。handler 检查 `mcause` 和 `mepc`，把 `mepc` 加 4 后 `mret`，
并在寄存器 x23 中累计 trap 次数；测试结束时要求恰好 12 次。

覆盖的 trap 和边界：

1. 未持有所有权执行 `msettyp`：非法指令（mcause=2）；
2. 未持有所有权读 `amestype`：非法指令；
3. 未持有所有权时关闭 `mstatus.MS`，再读本来允许无所有权访问的
   `ameown`：非法指令。这样 isolate 了 decode 侧的 MS-off 检查；
4. 持有所有权时写只读 `amenlen`（CSRRW）：非法指令；
5. 持有所有权时 `csrrs`/`csrrc x7, amenlen, x1`，其中 rs1 字段为 x1、
   但 x1=0：按 CSR 写语义仍应非法；该用例验证了 CSRRS/CSRRC 字段语义修复；
6. `csrrwi`/`csrrsi`/`csrrci` 写只读 `amenlen`（zimm 非零）：非法指令；
7. `msettyp M16`/`msettyp M31`：M 索引 16 和 31 越界，均为非法指令；
8. `asettyp Acc4` 越界 Acc 索引：非法指令。

未触发 trap 的边界/状态检查：

- 合法最高索引 `msettyp M15` / `mgettyp M15` 和 `asettyp Acc3` /
  `agettyp Acc3` 均成功，回读类型为 int32；
- 类型组合不匹配的 `madd.ew M2, M0, M1`（M0/M2 为 int32，M1 为 fp32）
  置 `amestatus.UN` 且不修改 M2；写 `amestatus` 清 UN 后回读为 0。

## 2. 全核结果

模型重新生成并重做 `-O1` MEFreeList 变通后运行：

| 测试 | 结果 |
|---|---|
| `build/ztt-exceptions.elf` | `-C 12000`，RC 0，pc `0x80000194`（`pass_loop`），`instrCnt=3638`，host 124.2 s；无 checksum，trap 次数和结果由分支自检 |

含该用例在内，重建后 16 个全核用例均在 M=16 参考下全部 RC 0、无
Difftest mismatch：smoke、move、high-read、五个指令扫频、三个基础 int32
memory 用例、两个 GEMM、管理、内存布局和本异常用例。

## 3. 修复：FU 非法指令的 mtval

首次运行在第一个“无所有权 msettyp”trap 上失败：

```
mtval different at pc = ..., right = 0x00000000a23e002b, wrong = 0x0000000000000000
```

参考模型在非法指令异常中把 `mtval` 写成故障指令的编码；XSAI 原来的
`TrapInstMod` 只捕获 decode 侧非法指令和 CSR fault，执行单元（Ztt FU）
上报的非法指令没有 trap instruction，最终 `mtval=0`。

修复在 `src/main/scala/xiangshan/backend/fu/NewCSR/NewCSR.scala`：
`TrapInstMod` 无效时用 ROB trap 记录中的故障指令编码作为 fallback。
修复后异常用例通过，且未影响其余全核用例。

## 4. 已知限制和依赖

- **M 寄存器参数与参考。** ZTT v0.6 将 `AME_NUM_M_REGS` 定义为实现参数，
  合法值为 16 或 32（`state.adoc` §3.1.1、`parameters.adoc` §4.3）；为
  16 时寄存器字段 16–31 必须触发 Illegal Instruction，16/32 配置不保证
  二进制兼容。XSAI 的 implementation-plan 和 `ZttParams.numM` 已选择 16；
  已从同一 AME_spike 源码构建 `kNumMRegisters=16` 的辅助参考
  `~/ame-spike-m16/difftest/build/riscv64-spike-so`，原
  `~/ame-spike/difftest/build/riscv64-spike-so` 仍为 32-M 参考。M16
  （首个非法索引）、M31（5 位字段最大值）和 M15 合法边界均已在 16-M
  参考下通过全核 Difftest，16 个常规全核用例也全部用该参考重跑通过；
  原 32-M 参考只适用于 M0–M15 的比较。`ZttIndexBoundaryIntegrationTest`
  继续在 ZttFU 级覆盖 M16/Acc4。
- **错位 Ztt 访存异常的 mtval 路径缺失。** 参考模型把 Ztt load/store
  的错位地址写入 `mtval`，而 XSAI 的 Ztt FU 异常未把有效地址送入
  CSR 的 `memExceptionVAddr`；对照运行中参考为 `0x800001c1`、DUT 为
  `0xb25302448bed3b22`。本用例因此未包含错位 Ztt 访存；模块级
  `ZttMisalignedIntegrationTest` 仍覆盖异常报告。补齐需要的异常地址
  通路尚未实现。
- **持有所有权时禁止软件清 `mstatus.MS` 的规则尚未实现。** 参考模型
  在 owned 状态下会把清 MS 的 CSR 写作为非法指令（对照实验：参考
  mcause=2、mtval=0x30073073；XSAI mcause=0、未 trap）。XSAI 的
  ownership 目前仅在 ZttCore 内部，不进入 CSR 的 mstatus 写权限路径。
  该状态转换限制的完整实现需要把 ownership 暴露到 CSR 检查/提交路径。
- 参考 AME_spike 支持的 datatype 范围比当前 XSAI 更宽（例如 int64），
  因此 UN 用例采用双方都判为不支持的 int32/fp32 混用 tuple，而不是
  依赖某个只在 XSAI 中不支持的 descriptor。
