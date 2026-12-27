# Ztt v0.6 IP and XSAI integration

This subproject contains the Ztt v0.6 IP and its XSAI integration.  The Ztt
decode table, `ZttFU`, BJU3 execute unit, full XSAI `Backend`, and a
MemBlock-side TileLink memory engine are wired.  Functional issue-queue/ROB
execution, TLB/permission/ordering semantics, and a closed full-core SoC run
remain open; `ZttLocalMem` is a verification-only stand-in.

Current integration status and test commands are summarized in
`docs/ztt/xsai-integration.md`.  The XSAI integration test suite has 73 tests:
138-encoding decode, the 42-entry CSR window, FU/ExeUnit execution, a 2D GEMM,
reductions and prefix, packed-type conversion, gather/scatter/zip/compare/bitwise, FP32 math (mrec/mexp2/msqrt/log2/cos/tanh/ldexp), broadcast moves/conversions/zero, scalar arithmetic/abs/absdiff/min-max, mstatus.MS dirty, misaligned exceptions, optional TLB translation with a dedicated Ztt DTLB requestor, TLB/TL page/access-fault propagation (engine and ExeUnit tested), full SoC elaboration, strided and transposed-strided memory, TL memory
engine and `ZttMemEngine`/`TLRAM` roundtrips, and full-Backend elaboration.

## Current configuration

| Parameter | Value |
|---|---|
| `N = sqrt(AME_NELEM)` | 4 |
| `AME_NELEM` | 16 |
| `AME_UNIT_DATATYPE_SIZE` | 32 |
| `AME_NUM_M_REGS` | 16 |
| `AME_NUM_ACC_REGS` | 4 |
| Supported datatypes | int32/uint32, packed/unpacked int8/int16 in selected paths, selected FP32 math paths |

The initial datatype set is 32-bit only.  This deliberately avoids pack/group
formation for 8/16/64-bit types until the 32-bit execution path is complete.
Unsupported operation/datatype tuples must follow v0.6: set
`amestatus.UN`, leave destinations unchanged, and do not raise an exception.

## Implemented in the current commit

- `ZttState`: 16 M registers, 4 Acc registers, Md/Ad sidecars, seven AME CSRs.
- `ame.acquire`/`ame.release`: ownership binding, descriptor validation,
  BAD_DESC/GRANTED status, initial-state binding, and `msInit` pulse.
- `msettyp`/`asettyp`/`mgettyp`/`agettyp`: supported type acceptance,
  raw-bit clearing, and sticky `UN` on unsupported tuples.
- `mzero.2d.m`/`mzero.2d.acc` for supported datatypes.
- CSR access rules from `state.adoc`/`backend_management.adoc`: MS Off
  rejection, ownership checks, read-only capability CSRs, and writable
  context CSRs.
- A temporary debug port used only by unit tests; the integration will tie it
  off.

## Running the tests

From the repository root, with Mill and Verilator on `PATH`:

```bash
mill -i ztt.test
mill -i xiangshan.test.testOnly xiangshan.ZttIntegrationTest
```

The current test suite covers reset/privilege gates, acquire descriptor
validation, initial-state binding, `msettyp` clearing and `UN`, `mzero`, and
CSR ownership rules.  It is expected to report all tests passed.

## Integer execution slice

- `ZttExec` implements `madd.ew`, `madd.ew.x`, `msub.ew`, and `msub.ew.x`
  for signed/unsigned 32-bit integer tuples.
- `ZttState` now has execution read ports for two M operands and three Md
  descriptors, plus an M write port and an UN-set input.
- FP32 and unimplemented operation/datatype tuples set `UN` and do not write.

## Integration wrapper

`ZttCore` connects `ZttState`, `ZttDecoder` and `ZttExec` for the implemented
integer instructions.  The command path remains separate from the raw
instruction path.  A directed end-to-end test sets types via `msettyp`, seeds
M registers, executes `madd.ew`, and checks the write back into M2.

## 2D matrix multiply

- `mmulacc.2d`, `mmulaccneg.2d`, `mmulatacc.2d`, `mmulataccneg.2d`,
  `mmulbtacc.2d`, `mmulbtaccneg.2d` are implemented for 4x4 signed/unsigned
  int32 tuples.
- `ZttState` now exposes Acc read/write and Ad read ports.  The matrix path
  uses the pre-instruction Acc seed and adds/subtracts the four products in
  deterministic order per spec.
- A direct ALU test checks the 4x4 result against a Scala reference.

## Bitwise and shift execution

- All 16 bitwise/shift instructions at `.ew`/`.ew.x` are implemented for
  32-bit integer tuples: and/and-not/or/or-not/xor plus logical and arithmetic
  shifts.
- `.x` shifts use the GPR scalar as the control amount and ignore `amestype`;
  `.x` logical operations take their scalar datatype from `amestype`.
- Shift results are explicitly truncated to the 32-bit element width after
  the Chisel dynamic-shift width extension.

## Compare and predication

- `mcmpge.ew`/`.x`, `mcmplt.ew`/`.x`, `mcmovge.ew`, `mcmovlt.ew`,
  `mselge.ew` and `msellt.ew` are implemented for int32 tuples.
- `mcmp*` compares two operands; `mcmov*`/`msel*` predicate on `ms1` versus
  zero.  `mcmov*` preserves the old destination bit-for-bit when false.
- A third M read port supplies the pre-instruction destination for `mcmov*`.

## State management

- `mmov.a.m`, `mmov.m.a`, `mmov.m.m`, `mrowid.ew`, `mcolid.ew`,
  `mzero.2d.m` and `mzero.2d.acc` are implemented for int32 state.
- The move instructions require matching M/Acc datatype descriptors.
- A third M read port is connected through `ZttCore` for pre-instruction
  destination reads.

## Integer arithmetic

- The integer elementwise arithmetic set is implemented for int32 tuples:
  absolute value, absolute difference, mean, half-difference, min/max,
  multiply, negate-multiply, multiply-accumulate, multiply-add, multiply-sub,
  plus the original add/sub and scalar forms.
- `mmean`/`mhdiff` use the destination datatype's rounding mode.  The
  implementation derives the integer rounding behavior from the descriptor.
- `mmulacc`/`mmuladd`/`mmulsub` use the pre-instruction destination, supplied
  by the third M read port.
- `mfrint*` remains FP-only and is not enabled for the integer-only baseline.

## Reduction and prefix

- All ten reduction/prefix instructions are implemented for int32 tuples:
  row/column inclusive prefix add and max, and row/column broadcast
  reductions for add, max and min.
- Prefix results are inclusive scans; reductions broadcast the final
  row/column value to the corresponding row/column.
- R1 field construction is exercised explicitly by the reduction tests.

## Permutation (first slice)

- `mcolbcast.ew.x`, `mrowbcast.ew.x`, `mcolshift.ew.x` and
  `mrowshift.ew.x` are implemented for int32 tuples.
- Broadcast indices are unsigned 32-bit and an index >= N raises an illegal
  instruction.  Shift offsets are signed 32-bit with zero fill, matching
  `D[i,j] = A[i,j+c]` / `A[i+c,j]`.
- Gather, scatter, zip and unzip remain for the next permutation increment.

## Permutation (gather/scatter)

- `mcolgather.ew`, `mrowgather.ew`, `mcolscatadd.ew`, `mcolscatmax.ew`,
  `mrowscatadd.ew` and `mrowscatmax.ew` are implemented for int32 tuples.
- Gather uses the low 2 bits of each index element; higher bits never trap.
- Scatter stages contributions in ascending row-major source order, starting
  from the pre-instruction destination, including collisions.

## Permutation complete

- `mcolzip.ew`, `mcolunzip.ew`, `mrowzip.ew` and `mrowunzip.ew` are
  implemented for int32 tuples, completing all 14 permutation instructions.
- Zip/unzip are dual-destination operations; a second M write port was added
  to `ZttExec`, `ZttCore` and `ZttState`.
- Equal `ms1`/`ms2` operands raise an illegal-instruction exception; differing
  datatypes set `UN` without writes.
- Byte-for-byte element movement preserves raw 32-bit payloads.

## Memory subsystem (first slice)

- A standalone `ZttMem` unit implements all ten int32 memory encodings:
  `mls.1r`, `mls.rm`, `mls.cm`, `mls.st`, `mls.tst` and their `mss.*`
  counterparts.
- Addresses follow the v0.6 common memory contract for row-major,
  column-major, strided-row and transposed-strided layouts.  `1r` ignores
  the datatype and uses 32-bit elements.
- Base addresses must be 4-byte aligned; unsupported types set `UN`.
- The first interface is a single-beat zero-latency request port, not an LSU
  adapter: end-to-end PMP/PMA verification, multi-cycle responses and ordering
  are still outstanding.
- A dedicated `mWriteEn/mWriteAddr/mWriteData` result port feeds M on loads.

## Memory path in ZttCore

- `ZttCore` now has a separate memory command port wired to `ZttMem`:
  `memStart/memInstr/memRs1/memRs2`, memory request/response ports, and
  `memDone/memBusy/memIllegal/memUnSet/memMisaligned`.
- Dedicated fourth M and Md read ports supply the store source and the
  programmed datatype to the memory unit without disturbing the raw ALU path.
- Memory loads commit through the first M write port; raw ALU and memory
  issue are mutually exclusive by contract.
- Tests load a row-major square through `ZttCore` and verify M0 in the
  architectural register file.

## Move and conversion (first slice)

- `mbcast.m.x`, `mconv.ew` and all eight `mmove{8,16,32,64}.{m.x,x.m}`
  instructions are implemented for the current 32-bit baseline.
- `mmove*.m.x` replaces one bit slice of the destination M register while
  preserving the other bits; `mmove*.x.m` zero-extends one slice to a GPR.
- `mbcast` sources its datatype from `X[rs2]` and accepts the matching int32
  tuple; `mconv` currently accepts only int32-to-int32 conversion.
- `ZttCore` exposes `gprWen/gprAddr/gprData` for the X-register writeback path.
- `mpack.ew.x` and `munpack.ew.x` are not supported because the baseline has
  no packed datatype descriptors.

## Interim performance characterization

- `docs/ztt/performance.md` records the current measurement method and a
  4x4 int32 GEMM cycle/instruction model.
- `ZttPerfTest` measures `mls.rm` as 17 cycles from setup through completion
  (1 setup + 16 element beats) under the zero-latency request port.
- The model compares 5 Ztt instructions / 50 beats with a 160-instruction
  scalar RV64GC baseline.  This is an IP-level estimate, not a full XSAI
  benchmark.

## FP32 rounding

- `mfrintm.ew`, `mfrintn.ew`, `mfrintp.ew` and `mfrintz.ew` are implemented
  for FP32 source/destination tuples.
- The unit uses a bit-level IEEE-754 FP32 path: special values and signed zero
  are preserved, fractional bits are rounded toward -inf, nearest-even, +inf
  or zero, and the rounded integral magnitude is normalized back to FP32.
- This is the first FP32 datatype support in the prototype; general FP32
  arithmetic and the Elementwise Math group remain.

## FP32 exponent scaling

- `mldexp.ew`, `mldexp.ew.x` and `mrdexp.ew` are implemented for FP32
  elements with an integer exponent.
- The path normalizes subnormal inputs, scales the exponent, preserves signed
  zero and infinity, handles overflow to infinity, and rounds subnormal
  results once to nearest-even.
- `mldexpacc.ew`, `mldexpacc.ew.x` and `mrdexpacc.ew` still need an FP32 add
  path.

## FP32 ldexp accumulate

- `mldexpacc.ew`, `mldexpacc.ew.x` and `mrdexpacc.ew` are implemented.
- They reuse the ldexp scaler and add the scaled value to the old
  destination through HardFloat's combinational `AddRecFN` (RNE).
- The ztt build now includes the repository's HardFloat source tree.
- Remaining math entries: mcos, mexp2, mlog2, mlog2sub(+.x), mrec, mrsqrt,
  msin, msqrt, msublog2(+.x), mtanh. `mpack`/`munpack` still need packed
  datatypes.

## Packed int8/int16

- Added int8/int16 and unsigned counterparts to the datatype descriptor
  support; they are packed relative to AME_UNIT_DATATYPE_SIZE=32.
- `mpack.ew.x` and `munpack.ew.x` are implemented for packed int8/int16 and
  non-packed int32 with matching signedness.
- Slot selection follows the low index bits, destination slots are preserved
  by read-modify-write, and unpack sign/zero-extends according to the packed
  source type.

## FP32 reciprocal and square root

- A sequential `ZttMath` unit implements `mrec.ew`, `msqrt.ew` and
  `mrsqrt.ew` for matching FP32 tuples.
- One HardFloat `DivSqrtRecFN_small` serves all 16 elements; `mrsqrt` uses a
  sqrt pass followed by a reciprocal pass.
- Tests compare reciprocal, square-root and reciprocal-square-root results
  against the host FP32 reference for a set of ordinary values.
- The remaining math instructions are the transcendental/log/exp family.

## Math path in ZttCore

- `ZttCore` exposes a separate math command port connected to `ZttMath`:
  `mathStart/mathInstr`, `mathDone/mathBusy/mathIllegal/mathUnSet`.
- Dedicated M and Md read ports supply the source square and the source/
  destination datatypes.  Math writeback shares the first M write port with
  the raw and memory paths.
- A core-level test runs `mrec.ew` through acquire/msettyp and verifies the
  result in an architectural M register.

## FP32 base-2 exponential

- `mexp2.ew` is implemented in the sequential `ZttMath` unit for matching
  FP32 tuples, keeping the table logic out of the combinational ZttExec.
- The implementation converts the input to signed Q9.23, splits it into an
  integer exponent and a Q0.23 fraction, evaluates 2^fraction from a
  1025-entry Q1.23 table with linear interpolation, and rescales by 2^n.
- The directed test uses a small ULP tolerance and covers zero, normal values,
  large positive and negative exponents, and underflow/overflow boundaries.
- `mexp2` is also reachable through the `ZttCore` math command path.
- Remaining math: mlog2, mlog2sub(.x), msublog2(.x), msin, mcos, mtanh.

## FP32 base-2 logarithm

- `mlog2.ew` is implemented in the sequential `ZttMath` unit.
- Normal and subnormal inputs are normalized to m in [1,2); a 1025-entry
  Q0.23 log2(1+fraction) table with linear interpolation supplies the
  fractional logarithm, and the integer exponent is added through HardFloat.
- Special cases cover positive/negative zero (-infinity), negative finite
  values (NaN), positive infinity (+infinity) and NaN.
- Tests compare ordinary, large/small and special values against the host
  FP32 reference with a small ULP tolerance.

## Biased log2 operations

- `mlog2sub.ew`, `mlog2sub.ew.x`, `msublog2.ew` and `msublog2.ew.x` are
  implemented in the sequential `ZttMath` unit.
- The matrix-matrix forms read two M sources; the scalar forms use a
  fixed-type scalar from `X[rs1]`.
- log2 of the absolute source follows the mlog2 path; the bias is combined
  with one HardFloat add/subtract.
- `ZttCore` now supplies the second M source, its datatype, the scalar and the
  scalar datatype through the math command path.

## FP32 sine and cosine

- `msin.ew` and `mcos.ew` are implemented in `ZttMath`.
- Input is range-reduced by multiplying with 1/(2*pi), flooring and taking the
  fractional part; a 1025-entry Q2.23 sine/cosine table with linear
  interpolation supplies the result.
- Tests use a 256-ULP / 1e-6 absolute tolerance and cover zero, +/-pi/2, pi,
  +/-2*pi and larger finite arguments.
- Accuracy is implementation-defined; the 1024-segment linear table shows
  errors on the order of tens of ULP away from zero and ~1e-7 absolute near
  zero for this prototype.

## FP32 hyperbolic tangent

- `mtanh.ew` is implemented in `ZttMath`.
- The magnitude is mapped to a 1025-entry Q2.23 tanh table over [0,8] with
  linear interpolation; values outside that range saturate to +/-1.
- Sign symmetry, signed zero, infinity and NaN are handled explicitly.
- Tests cover zero, small/large finite values, sign symmetry and saturation
  with a documented ULP/absolute tolerance.

## Raw management instructions

- The six resource/datatype management encodings (`ame.acquire`,
  `ame.release`, `agettyp`, `asettyp`, `mgettyp`, `msettyp`) now execute through
  the `ZttCore` raw-instruction path instead of only through the external
  command port.
- The core decodes the raw management instruction, drives the state command
  port with its index/descriptor operands, and writes the acquire status or
  gettyp descriptor to the destination GPR.
- The new core test exercises acquire, msettyp, mgettyp, asettyp, agettyp and
  release without using the command port.

## Single-issue interface

- `ZttIssue` wraps `ZttCore` with one `issueValid`/`issueReady`/`issueDone`
  instruction interface.  It decodes the instruction and routes it to the
  existing raw ALU/management, memory or sequential math path.
- The wrapper exposes a conventional completion pulse plus the GPR writeback
  and still exposes the memory request bus and CSR port.
- A core-level test issues management, `mexp2` and `mls.rm` through this single
  interface, checking ownership, GPR results, M results and completion.
- This is the instruction-side boundary intended for a future XSAI functional
  unit; the XSAI decode/ROB/LSU integration itself is still open.

## Current regression state

- Full standalone Ztt Verilator regression (`ztt.test`): **62/62 tests pass**,
  about 66 minutes on the current host.
- XSAI integration suite (`xiangshan.ZttIntegrationTest` plus
  `xiangshan.ZttDecodeAllTest`): **17 tests pass**.
- Production memory still uses the unconnected Ztt memory request port; only
  the verification-only `ZttLocalMem` exists.

## Next increments

The planned sequence is documented in
`docs/ztt/implementation-plan.md`: decoder, integer ALU, memory, 2D matrix
operations, FP32, wider datatypes, then XiangShan integration and performance
evaluation.

## Decoder

`ZttDecode.scala` contains the generated 138-entry v0.6 table.  The decoder
reports a stable opcode id and R3/R2/R1 format; instruction-specific field
extraction is left to the execution engine.  To regenerate the table:

```bash
python3 scripts/gen_ztt_decode.py data/ztt_v0_6.json > src/main/scala/ztt/ZttDecode.scala
```
