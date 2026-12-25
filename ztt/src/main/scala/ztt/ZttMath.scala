// Copyright (c) 2026 Futaba KUBUDS
//
// XiangShan is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
//          http://license.coscl.org.cn/MulanPSL2
//
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND,
// EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT,
// MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
//
// See the Mulan PSL v2 for more details.

package ztt

import chisel3._
import chisel3.util._
import hardfloat._

/** Sequential FP32 reciprocal and square-root path.
  *
  * This unit covers mrec, msqrt and mrsqrt for matching FP32 source/destination
  * tuples.  It uses one HardFloat DivSqrtRecFN_small and walks the 16
  * elements.  mrsqrt performs a sqrt pass followed by a reciprocal pass.
  * The general transcendental instructions are not part of this unit.
  */
class ZttMath(val p: ZttParams = ZttParams()) extends Module {
  val io = IO(new Bundle {
    val start = Input(Bool())
    val instr = Input(UInt(32.W))
    val mData = Input(UInt(p.mWidth.W))
    val srcType = Input(UInt(32.W))
    val dstType = Input(UInt(32.W))
    val owned = Input(Bool())

    val mWriteEn = Output(Bool())
    val mWriteAddr = Output(UInt(p.mIdxWidth.W))
    val mWriteData = Output(UInt(p.mWidth.W))

    val busy = Output(Bool())
    val done = Output(Bool())
    val illegal = Output(Bool())
    val unSet = Output(Bool())
  })

  private val idle :: issue :: waitResult :: doneState :: Nil = Enum(4)
  val state = RegInit(idle)
  val elem = RegInit(0.U(4.W))
  val buf = RegInit(VecInit(Seq.fill(16)(0.U(32.W))))
  val mDataReg = RegInit(0.U(p.mWidth.W))
  val mIdxReg = RegInit(0.U(p.mIdxWidth.W))
  val tmp = RegInit(0.U(32.W))
  val phase = RegInit(0.U(1.W))
  val isRecReg = RegInit(false.B)
  val isSqrtReg = RegInit(false.B)
  val isRsqrtReg = RegInit(false.B)
  val errorKind = RegInit(0.U(2.W))

  val decoder = Module(new ZttDecoder)
  decoder.io.instr := io.instr

  val isRecNow = decoder.io.op === ZttOp.mrecEw
  val isSqrtNow = decoder.io.op === ZttOp.msqrtEw
  val isRsqrtNow = decoder.io.op === ZttOp.mrsqrtEw
  val isMathNow = isRecNow || isSqrtNow || isRsqrtNow
  val mIdxNow = decoder.io.instr(11, 7)

  val badOp = !decoder.io.legal || !isMathNow
  val badIdx = mIdxNow >= p.numM.U
  val badType = !(ZttType.isFP32(io.srcType) && ZttType.isFP32(io.dstType) && io.srcType === io.dstType)
  val illegalNow = badOp || badIdx || !io.owned
  val unSetNow = !illegalNow && badType
  val errorNow = illegalNow || unSetNow

  val mDataVec = mDataReg.asTypeOf(Vec(16, UInt(32.W)))
  val x = mDataVec(elem)
  val one = "h3f800000".U(32.W)
  val xRec = recFNFromFN(8, 24, x)
  val oneRec = recFNFromFN(8, 24, one)
  val tmpRec = recFNFromFN(8, 24, tmp)
  val sqrtOp = Mux(isSqrtReg, true.B, Mux(isRsqrtReg, phase === 0.U, false.B))
  val aRec = Mux(isRecReg, oneRec, Mux(isSqrtReg, xRec, Mux(phase === 0.U, xRec, oneRec)))
  val bRec = Mux(isRecReg, xRec, Mux(isSqrtReg, oneRec, Mux(phase === 0.U, oneRec, tmpRec)))
  val div = Module(new DivSqrtRecFN_small(8, 24, 16))
  val outValid = Mux(isRsqrtReg && phase === 1.U, div.io.outValid_div,
    Mux(isSqrtReg || isRsqrtReg, div.io.outValid_sqrt, div.io.outValid_div))

  div.io.inValid := state === issue
  div.io.sqrtOp := sqrtOp
  div.io.a := aRec
  div.io.b := bRec
  div.io.roundingMode := 0.U(3.W)
  div.io.detectTininess := 0.U(1.W)
  val result = fNFromRecFN(8, 24, div.io.out)

  when(io.start && state === idle) {
    state := Mux(errorNow, doneState, issue)
    elem := 0.U
    phase := 0.U
    buf := VecInit(Seq.fill(16)(0.U(32.W)))
    mDataReg := io.mData
    mIdxReg := mIdxNow(p.mIdxWidth - 1, 0)
    isRecReg := isRecNow
    isSqrtReg := isSqrtNow
    isRsqrtReg := isRsqrtNow
    errorKind := Mux(illegalNow, 1.U, Mux(unSetNow, 2.U, 0.U))
  }

  when(state === issue && div.io.inReady) {
    state := waitResult
  }

  when(state === waitResult && outValid) {
    when(isRsqrtReg && phase === 0.U) {
      tmp := result
      phase := 1.U
      state := issue
    }.otherwise {
      buf(elem) := result
      when(elem === 15.U) {
        state := doneState
      }.otherwise {
        elem := elem + 1.U
        phase := 0.U
        state := issue
      }
    }
  }

  when(state === doneState) {
    state := idle
    elem := 0.U
  }

  io.mWriteEn := state === doneState && errorKind === 0.U
  io.mWriteAddr := mIdxReg
  io.mWriteData := buf.asUInt
  io.busy := state =/= idle
  io.done := state === doneState
  io.illegal := state === doneState && errorKind === 1.U
  io.unSet := state === doneState && errorKind === 2.U
}
