# Ztt 全核指令与内存布局扫频及源字段/状态修复

日期：2026-12-28

本文记录全核 `ZttDifftestConfig` 上按批次覆盖全部 138 条 Ztt 指令的自检，
以及验证中发现的 `mmove*.m.x` / `mmove*.x.m` 源字段顺序错误和 Ztt CSR
状态脏标记问题。旧全核构建的冒烟和内存用例没有覆盖 `mmove*.m.x` 的
字段语义，直到本批用例才暴露。

## 1. 新增用例

- `docs/ztt/software/ztt-move-fields.S`
  - 覆盖全部 8 条 debug move：`mmove{8,16,32,64}.{m.x,x.m}`。
  - 按 v0.6 规范使用 `field[19:15]` 作为数据/M 源、`field[24:20]` 作为
    GPR position 字段；position 寄存器选用高寄存器 `x20`，同时验证
    position 的寄存器号不会误当成 M 索引。
  - 每条 move 写后立即读回并与预期值比较；64 位值
    `0x0123456789abcdef` 覆盖四种宽度。
- `docs/ztt/software/ztt-sweep-int1d.S`
  - 由 `docs/ztt/software/gen_ztt_sweep.py` 生成。
  - 覆盖 51 条整数 one-dimensional 指令：算术（含 `.ew`/`.ew.x`）、
    位运算（含 `.ew`/`.ew.x`）和比较/选择。
  - 初始化 M1=1..16、M2=16..1，每个 case 用 `msettyp M0` 清零，执行指令后
    通过 `mmove32.x.m` 读取 M0 的 0/5/10/15 lane，混合为 64-bit checksum。
  - 生成器支持只输出 signature（不比较）的模式；先用 AME_spike
    `--log-commits` 运行 signature 版本，读取对 `sweep_sig` 的 store，
    再把期望 checksum 写回最终测试。本版期望 checksum 为
    `0x4ea80bee2ae5a12f`。
  - `.ew.x` 的标量源类型来自 CSR `amestype`。初版扫频没有设置该 CSR，
    标量 case 会按 unsupported datatype tuple 执行而不写回 M0；现在程序
    开头通过 `csrw amestype, x28` 把标量类型设置为 int32，已重新生成并
    重新确认 checksum。

`ztt-sweep-int1d.S` 覆盖的指令族：

- 算术：`mabs`（仅 `.ew`）、`mabsdiff`、`madd`、`mhdiff`、`mmax`、`mmean`、
  `mmin`、`mmul`、`mmulacc`、`mmulaccneg`、`mmuladd`、`mmulneg`、`mmulsub`、
  `msub`，每个适用 `.ew` 和 `.ew.x`；
- 位运算：`mand`、`mandnot`、`mor`、`mornot`、`msll`、`msra`、`msrl`、
  `mxor`，每个 `.ew` 和 `.ew.x`；
- 比较/选择：`mcmovge.ew`、`mcmovlt.ew`、`mcmpge.ew/.ew.x`、
  `mcmplt.ew/.ew.x`、`mselge.ew`、`msellt.ew`。

自检的 checksum 不能替代每 lane 的检查：Difftest 仍会逐个比较
`mmove32.x.m` 写出的 GPR，checksum 作为裸机自我判定和额外的整体约束。

## 2. 发现的 move 源字段问题

Ztt v0.6 规范把 debug move 的源字段放成非标准顺序：

```text
mmove*.m.x md, rs2, rs1   data = X[rs2] (field[19:15]), position = X[rs1] (field[24:20])
mmove*.x.m rd, ms2, rs1   M source = field[19:15],        position = X[rs1] (field[24:20])
```

本实现原来把 GPR 源值按常规 `inst.RS1 -> source0`、`inst.RS2 -> source1`
送入 Ztt 引擎，同时 `ZttExec` 按“source0 为 position、source1 为 data”的
内部约定使用；对 `.m.x`，数据/position 因此与规范相反。对 `.x.m`，M 源
也从错误的 `field[24:20]` 读出，并且 `field[24:20]` 的 GPR 编号被当成
M 索引参与 range check。

最小复现的结果（旧 RTL）：

```text
# spike（按规范字段编码）通过；旧 DUT 读回值为 0，而不是 0x12345678
```

最初生成的全核扫频在 M2 初始化阶段即失败：

```text
t2 different at pc = 0x0080000060, right = 0, wrong = 1
ABORT，instrCnt = 226, cycleCnt = 4687
```

修复分两处：

- `src/main/scala/xiangshan/backend/decode/DecodeUnit.scala`
  - 对 opcode=0x2b、funct7=0x59..0x60 的 Ztt move，交换 `lsrc(0/1)`：
    source0 取 `inst.RS2`（规范 position），source1 取 `inst.RS1`
    （规范数据或 M 源字段）。
  - funct7 0x59..0x60 只对应这 8 条 move；限定 opcode 防止误伤 Ztt CSR。
- `ztt/src/main/scala/ztt/ZttExec.scala`
  - `mmove*.x.m` 的 M 源改为从 `instr[19:15]` 读取，并用该字段做 M 索引
    range check；不再把 position 的 GPR 编号当成 M 索引。
  - 对 debug move 未使用的 M 读端口显式置 0，避免用 GPR 字段索引 M 文件。

现有单元/集成用例中直接通过 ZttFU 端口送值、但仍用旧字段选择 M 源的
`mmove32.x.m` 用例已同步改为 `field[19:15]`；完整源代码补丁包含这些
修改。

## 3. 回归结果

当前可复现的本地测试：

| 测试 | 结果 |
|---|---|
| `ztt.ZttMoveTest` | 4/4 通过；新增 `.x.m` M 源字段/position 非 M 索引断言 |
| `xiangshan.ZttDecodeAllTest` | 4/4 通过；新增 move 源槽交换断言与 CSR 窗口保持不变 |
| `xiangshan.ZttGatherIntegrationTest` | 1/1 通过（约 426 s），验证 ZttFU 真实 M 源读取 |

全核 Difftest（使用更新后的 RTL 和当前 `-O1` MEFreeList 构建变通，
rebuilt `ZttDifftestConfig`/单核模型）：

| 测试 | 结果 |
|---|---|
| `build/ztt-move-fields.elf` | `-C 8000`，RC 0，pc `0x800000c0`（`pass_loop`），`instrCnt=2090`，host 80.3 s |
| `build/ztt-sweep-int1d.elf` | `-C 25000`，RC 0，pc `0x800010d0`（`pass_loop`），`instrCnt=8722`，host 270.0 s；checksum `0x4ea80bee2ae5a12f` |
| `build/ztt-high-read.elf` | `-C 8000`，RC 0，pc `0x80000038`；验证本次模型的 `-O1` 构建变通 |

即：旧模型在早期未按规范字段编码的扫频上触发 `t2` 不匹配；本批按规范
字段编码的同一组指令在修复后的模型上完成 checksum 自检并通过 Difftest。
`ztt-move-fields.elf` 还验证了高 position 寄存器号 `x20` 不会误触发 M
索引异常。

同一重建模型上的既有全核回归（均 RC 0、无 Difftest mismatch）：

| 测试 | 周期上限 | 结束 PC | host time |
|---|---:|---|---:|
| `ztt-smoke.elf` | 5000 | `0x80000030` | 55.9 s |
| `ztt-mem-load-i32.elf` | 8000 | `0x80000058`（`pass_loop`） | 94.6 s |
| `ztt-mem-roundtrip-i32.elf` | 8000 | `0x8000005c`（`pass_loop`） | 94.6 s |
| `ztt-mem-store-i32-cbo.elf` | 8000 | `0x80000060`（`pass_loop`） | 98.2 s |
| `ztt-gemm-i32-one.elf` | 12000 | `0x800000d8`（`pass_loop`） | 132.6 s |
| `ztt-gemm-i32-four.elf` | 40000 | `0x800000d8`（`pass_loop`） | 355.6 s |

因此本次 move 字段修复没有回退已有的 int32 内存/GEMM 全核路径。

## 4. 第二批：M 目的寄存器整数指令（30 条）

新增 `docs/ztt/software/ztt-sweep-mperm.S`，由
`docs/ztt/software/gen_ztt_mperm_sweep.py` 生成，覆盖：

- 前缀/归约 10 条：`mprefix{add,max}.{row,col}`、
  `mreduce{add,max,min}.{row,col}`；
- row/column 广播、移位、gather、scatter 10 条；
- row/column zip/unzip 4 条；
- `mrowid.ew`、`mcolid.ew`、`mzero.2d.m`、`mmov.m.m`、`mconv.ew`、
  `mbcast.m.x` 6 条。

用例设置：

- M1=1..16、M2=16..1、M4=257..272、M5=272..257，全部 int32；M1/M2 用于
  常规源操作数，M4/M5 专用于 zip/unzip，避免破坏 M0..M2 的源数据模式。
- 每个 case 先用 `msettyp M0, x28` 清 M0；一般指令读 M0，zip/unzip 读
  M4/M5 的 0/5/10/15 lane 并混入 checksum。
- 广播使用有效标量索引 `x6=1`；移位使用 `x5=5`；`mbcast` 的数据/类型
  寄存器分别为 `x5`/`x4`（`x4=0x48000020`）。
- `mpack.ew.x`/`munpack.ew.x` 需要混合 packed/non-packed 类型，本批暂未
  加入（见第 5 节）。

全核结果（重建模型，`-O1` MEFreeList 变通）：

| 测试 | 结果 |
|---|---|
| `build/ztt-sweep-mperm.elf` | `-C 20000`，RC 0，pc `0x80000ba0`（`pass_loop`），`instrCnt=6486`，host 222.0 s；checksum `0x972454d66da36275` |

随后在同一模型上复跑 `ztt-smoke.elf`、`ztt-move-fields.elf` 和
`ztt-sweep-int1d.elf`，均 RC 0、无 Difftest mismatch。

## 5. 第三批：Acc/2D 与 packed move（11 条）

新增 `docs/ztt/software/ztt-sweep-acc.S`，由
`docs/ztt/software/gen_ztt_acc_sweep.py` 生成，覆盖：

- `mmov.a.m`、`mmov.m.a`、`mzero.2d.acc` 3 条；
- `mmulacc.2d`、`mmulaccneg.2d`、`mmulatacc.2d`、
  `mmulataccneg.2d`、`mmulbtacc.2d`、`mmulbtaccneg.2d` 6 条；
- `mpack.ew.x`、`munpack.ew.x` 2 条。

用例设置：

- M1=1..16、M2=16..1、M3=32..47、M7=1..16，均为 int32；
  M6/M9 为 int8 packed，M8 为 int32。
- Acc0 以 `asettyp` 配置为 int32。Acc 结果类 case 先以
  `mzero.2d.acc` 清零，可用 `mmov.a.m` 从 M3 注入非零初值；执行后用
  `mmov.m.a` 把 Acc0 拷到 M0，再经 `mmove32.x.m` 读回。
- `mpack.ew.x` 使用旧的 packed M6（全 0xaaaaaaaa 字）和 int32 M7；
  `munpack.ew.x` 使用 packed int8 M9（slot 1 字节 0x80..0x8f）和 int32 M8；
  pack/unpack 的标量 slot 索引为 `x6=1`。
- 观察 lane 为 0/4/5/15；对 mpack 这样既覆盖未改动的 slot 字，也覆盖被
  替换的 slot 1 字。

全核结果（重建模型，`-O1` MEFreeList 变通）：

| 测试 | 结果 |
|---|---|
| `build/ztt-sweep-acc.elf` | `-C 20000`，RC 0，pc `0x8000056c`（`pass_loop`），`instrCnt=6834`，host 176.5 s；checksum `0xcc6ed6d889d4c035` |

## 6. 第四批：FP32 frint 与 scale（10 条）

新增 `docs/ztt/software/ztt-sweep-fpscale.S`，由
`docs/ztt/software/gen_ztt_fpscale_sweep.py` 生成，覆盖：

- `mfrintm.ew`、`mfrintn.ew`、`mfrintp.ew`、`mfrintz.ew` 4 条；
- `mldexp.ew`、`mldexp.ew.x`、`mldexpacc.ew`、`mldexpacc.ew.x`、
  `mrdexp.ew`、`mrdexpacc.ew` 6 条。

用例设置：

- M1 为 FP32 数据（含正负小数、2 的幂等）；M2 先为 FP32 数据供 X 形式
  使用，随后用 `msettyp M2, x27` 切换为 int32 并填入指数 1..16，供
  non-X 形式使用。标量指数为 `x5=2`。
- 每个 case 清 M0 为 FP32；X 形式从 M2 读 FP32 数据，non-X 形式从 M1/M2
  读 FP32 数据和 int32 指数；观察 M0 的 0/4/5/15 lane。
- 本批只选用 `frint`/`ldexp`/`rdexp` 这些可由标准精确舍入和指数缩放
  定义的路径；不涉及 CORE-MATH 逐位可能不同的超越函数近似。

全核结果（重建模型，`-O1` MEFreeList 变通）：

| 测试 | 结果 |
|---|---|
| `build/ztt-sweep-fpscale.elf` | `-C 15000`，RC 0，pc `0x80000434`（`pass_loop`），`instrCnt=4893`，host 157.0 s；checksum `0xbc78cf1704018f01` |

## 7. 第五批：FP32 trans/derived（12 条）

新增 `docs/ztt/software/ztt-sweep-fpmath.S`，由
`docs/ztt/software/gen_ztt_fpmath_sweep.py` 生成，覆盖：

- 一元 FP32：`mcos.ew`、`mexp2.ew`、`mlog2.ew`、`mrec.ew`、`mrsqrt.ew`、
  `msin.ew`、`msqrt.ew`、`mtanh.ew` 8 条；
- log2 派生：`mlog2sub.ew`、`mlog2sub.ew.x`、`msublog2.ew`、
  `msublog2.ew.x` 4 条。

用例设置：

- M1/M2 设为 FP32；`amestype` CSR 设为 FP32，供 X 形式标量使用；
  X 形式标量为 `x5=1.0f`，观察 M0 的 0/4/5/15 lane。
- 输入选用精确可表示的特殊点：trig 用 ±0，`mexp2` 用整数指数 -4..11，
  `mlog2`/`mrec` 用 2 的幂，`msqrt` 用 1..16 的平方，`mrsqrt` 用 4 的幂；
  non-X 派生用 M1=2 的幂、M2=1.0，X 派生用 M2=2 的幂。
- 目的 M0 在每 case 前清为 FP32。checksum 由 AME_spike/CORE-MATH 参考
  生成。输入均选择 RTL 近似与参考函数应逐位一致的特殊值；任意输入的
  超越函数近似精度仍由带容差的单元测试覆盖，本扫频不证明一般输入下的
  逐位一致性。

全核结果（重建模型，`-O1` MEFreeList 变通）：

| 测试 | 结果 |
|---|---|
| `build/ztt-sweep-fpmath.elf` | `-C 40000`，RC 0，pc `0x80000594`（`pass_loop`），`instrCnt=16279`，host 463.4 s；checksum `0x0da335032b302680` |

## 8. 第六批：管理与所有权状态（6 条）

`docs/ztt/software/ztt-mgmt-state.S` 是手写、分支自检的 bare-metal 用例，
覆盖 `ame.acquire`、`ame.release`、`agettyp`、`asettyp`、`mgettyp`、
`msettyp` 以及管理状态：

- acquire 前读取 `amenlen=4`、`ameudsz=32`、`ameown=0`；
- 非法 descriptor 的 acquire 返回 BAD_DESC（8）且不改变 ownership；
- 合法 acquire 返回 GRANTED（1）并置位 `ameown`；
- `amestype` CSR 的读/写，`msettyp`/`mgettyp` 与 `asettyp`/`agettyp`；
- 已持有所有权时再次 acquire 仍返回 GRANTED 且保持状态；
- release 清 ownership；再次 acquire 后状态确实回到初始零值。

该测试首次运行暴露了一个 RTL 状态脏标记问题：读取 `amenlen` 后
`mstatus.MS` 被标成 Dirty，而参考模型只在实际写入可写 Ztt CSR
（CC2/CC4/CC5/800）时置 Dirty。根因是 `ZttStateDirty.mayModify` 把
所有 `FuType.ztt` 的 CSR 指令都当成可能修改状态。修复内容：

- `ztt/src/main/scala/ztt/ZttStateDirty.scala` 按 CSR 目标是否可写、
  以及 CSRRS/CSRRC/立即数形式是否带写语义来分类；
- `ztt/src/main/scala/ztt/ZttCore.scala` 的 `csrWrite` 改为按
  rs1/zimm 字段判断写语义（CSRRW/CSRRWI 总是写；CSRRS/CSRRC 及立即数
  形式在字段非零时写），即使寄存器运行时值为零也按写处理；
- 扩展 `ZttStateDirtyTest` 和 `ZttCsrIntegrationTest`，本地 5 个定向测试
  通过。

全核结果（重建 `ZttDifftestConfig` 模型并重做 `-O1` MEFreeList 变通）：

| 测试 | 结果 |
|---|---|
| `build/ztt-mgmt-state.elf` | `-C 8000`，RC 0，pc `0x800001c0`（`pass_loop`），`instrCnt=1930`，host 79.9 s；无 checksum，全部结果由分支自检 |

重建后重跑既有全部全核用例：`ztt-smoke`、`ztt-move-fields`、
`ztt-high-read`、`ztt-sweep-int1d`、`ztt-sweep-mperm`、`ztt-sweep-acc`、
`ztt-sweep-fpscale`、`ztt-sweep-fpmath`、三个 int32 memory 用例、
`ztt-gemm-i32-one`、`ztt-gemm-i32-four`，均 RC 0、无 Difftest mismatch。

## 9. 第七批：内存布局（10 条）

`docs/ztt/software/ztt-mem-layouts.S` 是手写、分支自检的 bare-metal 用例，
覆盖 `mls.1r/rm/cm/st/tst` 和 `mss.1r/rm/cm/st/tst`：

- 5 种 load 分别从 row-major、column-major、32-byte stride 行段和
  transposed-stride 列段读出逻辑方阵 1..16，再用 `mmove32.x.m` 检查
  M0 的全部 16 个元素；
- 5 种 store 先把 M0 填为 1..16，再写入私有输出缓冲区（stride 布局使用
  32 字节 stride），对输出行发出 `cbo.inval` 后用标量 load 检查全部期望字。
  strided 输出还检查未写入的 gap 字仍保持 sentinel，确认没有越界写；
- 该测试也用带 `_zicbom` 的 AME_spike 运行验证；全核侧因 Ztt store 走
  非缓存路径，使用同样的 `cbo.inval` 维护步骤。

全核结果（重建 `ZttDifftestConfig` 模型并重做 `-O1` MEFreeList 变通）：

| 测试 | 结果 |
|---|---|
| `build/ztt-mem-layouts.elf` | `-C 40000`，RC 0，pc `0x8000022c`（`pass_loop`），`instrCnt=12046`，host 368.5 s；无 checksum，全部结果由分支自检 |

## 10. 仍未完成

- 指令级读值自检已覆盖 138/138 条。但还没有一个单次运行中串联全部指令
  的长负载；仍需优先补：
  - 异常/边界用例见 [full-core-exceptions.md](full-core-exceptions.md)：
    已覆盖无所有权、`mstatus.MS` off、只读 CSR 的寄存器/立即数写形式、
    Acc 越界、unsupported tuple 置 `amestatus.UN` 和合法 M15/Acc3 边界；
    仍缺错位 Ztt 访存的 `mtval` 路径、M 索引越界（ZTT v0.6 的参数允许
    M=16 或 32；实现选择 16，当前参考为 32）以及 owned 状态下清
    `mstatus.MS` 的合法性规则；
  - 更大的单次负载：16 轮 int32 GEMM 的全核版本已通过（见
    [full-core-performance.md](full-core-performance.md)）；仍需
    FP32 2D/访存、kernel/OpenBLAS/llama.cpp 和多核负载。
- 当前 XSAI 的 Ztt 2D 算术和 `ZttMem` 仍主要支持 int32，FP32 2D/访存
  尚未实现；更大 FP32/多核负载仍受此限制。
- 全核模型仍需要 `VSimTop_MEFreeList__0.cpp` 的 `-O1` 构建变通；生成
  表达式/构建规则尚未固化为可复现脚本。
