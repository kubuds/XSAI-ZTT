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
import hardfloat.consts._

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
    val mDataB = Input(UInt(p.mWidth.W))
    val scalar = Input(UInt(64.W))
    val srcType = Input(UInt(32.W))
    val bType = Input(UInt(32.W))
    val scalarType = Input(UInt(32.W))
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

  private val idle :: issue :: waitResult :: exp2State :: log2State :: trigState :: tanhState :: doneState :: Nil = Enum(8)
  val state = RegInit(idle)
  val elem = RegInit(0.U(4.W))
  val buf = RegInit(VecInit(Seq.fill(16)(0.U(32.W))))
  val mDataReg = RegInit(0.U(p.mWidth.W))
  val mDataBReg = RegInit(0.U(p.mWidth.W))
  val scalarReg = RegInit(0.U(32.W))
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
  val isMexp2Now = decoder.io.op === ZttOp.mexp2Ew
  val isMlog2Now = decoder.io.op === ZttOp.mlog2Ew
  val isMsinNow = decoder.io.op === ZttOp.msinEw
  val isMcosNow = decoder.io.op === ZttOp.mcosEw
  val isTrig = isMsinNow || isMcosNow
  val isMtanhNow = decoder.io.op === ZttOp.mtanhEw
  val isMlog2SubNow = decoder.io.op === ZttOp.mlog2subEw || decoder.io.op === ZttOp.mlog2subEwX
  val isMlog2SubXNow = decoder.io.op === ZttOp.mlog2subEwX
  val isMsubLog2Now = decoder.io.op === ZttOp.msublog2Ew || decoder.io.op === ZttOp.msublog2EwX
  val isMsubLog2XNow = decoder.io.op === ZttOp.msublog2EwX
  val isXDerived = isMlog2SubXNow || isMsubLog2XNow
  val isDerived = isMlog2SubNow || isMsubLog2Now
  val isSqrtNow = decoder.io.op === ZttOp.msqrtEw
  val isRsqrtNow = decoder.io.op === ZttOp.mrsqrtEw
  val isMathNow = isRecNow || isSqrtNow || isRsqrtNow || isMexp2Now || isMlog2Now || isTrig || isMtanhNow || isDerived
  val mIdxNow = decoder.io.instr(11, 7)

  val badOp = !decoder.io.legal || !isMathNow
  val badIdx = mIdxNow >= p.numM.U
  val typeOk = Mux(isDerived,
    Mux(isXDerived,
      ZttType.isFP32(io.dstType) && ZttType.isFP32(io.bType) && ZttType.isFP32(io.scalarType),
      ZttType.isFP32(io.dstType) && ZttType.isFP32(io.srcType) && ZttType.isFP32(io.bType)),
    ZttType.isFP32(io.dstType) && ZttType.isFP32(io.srcType) && io.srcType === io.dstType)
  val badType = !typeOk
  val illegalNow = badOp || badIdx || !io.owned
  val unSetNow = !illegalNow && badType
  val errorNow = illegalNow || unSetNow

  val exp2Table = VecInit((0 to 1024).map { i =>
    BigInt((Math.pow(2.0, i.toDouble / 1024.0) * 8388608.0).round).U(25.W)
  })
  def ldexpFp32(a: UInt, b: SInt, negate: Bool): UInt = {
    val sign = a(31)
    val exp = a(30, 23)
    val frac = a(22, 0)
    val bExt34 = Cat(Fill(2, b(31)), b).asSInt
    val bEff = Mux(negate, -bExt34, bExt34)
    val zeroIn = exp === 0.U && frac === 0.U
    val specialIn = exp === 255.U
    val mant = Mux(exp === 0.U, frac, Cat(1.U(1.W), frac))
    val eBase = Mux(exp === 0.U, 1.U(9.W), exp)
    val e = eBase.asSInt + bEff
    val msbM = Mux(mant === 0.U, 23.U, 23.U - PriorityEncoder(mant.asBools.reverse))
    val lShift = 23.U - msbM
    val mantN = (mant << lShift)(23, 0)
    val eN = e - lShift.pad(34).asSInt
    val normalOut = Cat(sign, eN(7, 0), mantN(22, 0))
    val overflowOut = Cat(sign, 255.U(8.W), 0.U(23.W))
    val shift = 1.U(34.W) - eN.asUInt
    val shiftClamped = Mux(shift > 24.U, 24.U(5.W), shift(4, 0))
    val q = mantN >> shiftClamped
    val rem = mantN - ((q << shiftClamped)(23, 0))
    val half = Mux(shift >= 25.U, 1.U(25.W) << 24, 1.U(25.W) << (shift(4, 0) - 1.U))
    val rem25 = Cat(0.U(1.W), rem)
    val roundEven = (rem25 > half) || ((rem25 === half) && q(0))
    val qR = Cat(0.U(1.W), q) + roundEven
    val minNormal = qR === (1.U(25.W) << 23)
    val subOut = Mux(minNormal, Cat(sign, 1.U(8.W), 0.U(23.W)), Cat(sign, 0.U(8.W), qR(22, 0)))
    val under = Mux(eN > 0.S, normalOut, subOut)
    Mux(zeroIn || specialIn, a, Mux(eN >= 255.S, overflowOut, under))
  }
  def exp2Fp32(x: UInt): UInt = {
    val sign = x(31)
    val exp = x(30, 23)
    val frac = x(22, 0)
    val sig = Cat(1.U(1.W), frac)
    val isZero = exp === 0.U && frac === 0.U
    val isInf = exp === 255.U && frac === 0.U
    val isNaN = exp === 255.U && frac =/= 0.U
    val isNegInf = sign && isInf
    val maxQ = (128 << 23).S(34.W)
    val minQ = (-(150 << 23)).S(34.W)
    val qAbs = Mux(exp < 127.U,
      sig >> (127.U - exp),
      (sig << (exp - 127.U))(33, 0))
    val rawQ = Mux(sign, (0.U(34.W) - qAbs).asSInt, qAbs.asSInt)
    val xq = Mux(exp >= 135.U, Mux(sign, minQ, maxQ), rawQ)
    val clamped = Mux(xq > maxQ, maxQ, Mux(xq < minQ, minQ, xq))
    val n = (clamped >> 23).asSInt
    val fQ = (clamped - (n << 23)).asUInt
    val idx = fQ(23, 13)
    val r = fQ(12, 0)
    val base = exp2Table(idx)
    val next = exp2Table((idx + 1.U)(10, 0))
    val delta = next - base
    val p = base + ((delta * r) >> 13)
    val rounded = Mux(p >= (1 << 24).U, "h40000000".U(32.W),
      Cat(0.U(1.W), 127.U(8.W), (p - (1 << 23).U)(22, 0)))
    val scaled = ldexpFp32(rounded, n.pad(34), false.B)
    val specialInf = Mux(sign, 0.U(32.W), x)
    Mux(isNaN, x, Mux(isInf, specialInf, Mux(isZero, "h3f800000".U(32.W), scaled)))
  }

  val log2Table = VecInit((0 to 1024).map { i =>
    BigInt((Math.log(1.0 + i.toDouble / 1024.0) / Math.log(2.0) * 8388608.0).round).U(24.W)
  })
  def addFp32(a: UInt, b: UInt): UInt = {
    val adder = Module(new AddRecFN(8, 24))
    adder.io.subOp := false.B
    adder.io.a := recFNFromFN(8, 24, a)
    adder.io.b := recFNFromFN(8, 24, b)
    adder.io.roundingMode := round_near_even
    adder.io.detectTininess := false.B
    fNFromRecFN(8, 24, adder.io.out)
  }
  def subFp32(a: UInt, b: UInt): UInt = addFp32(a, b ^ "h80000000".U(32.W))

  def intToFp32(x: SInt): UInt = {
    val isZero = x === 0.S
    val sign = x(31)
    val abs = Mux(sign, -x, x).asUInt
    val msb = 31.U - PriorityEncoder(abs.asBools.reverse)
    val exp = 127.U(8.W) + msb
    val frac = (abs << (23.U - msb))(22, 0)
    Mux(isZero, 0.U(32.W), Cat(sign, exp(7, 0), frac))
  }
  def fixedQ23ToFp32(p: UInt): UInt = {
    val isZero = p === 0.U
    val msb = 23.U - PriorityEncoder(p.asBools.reverse)
    val exp = 104.U(8.W) + msb
    val frac = (p << (23.U - msb))(22, 0)
    Mux(isZero, 0.U(32.W), Cat(0.U(1.W), exp(7, 0), frac))
  }
  def log2Fp32(x: UInt): UInt = {
    val sign = x(31)
    val exp = x(30, 23)
    val frac = x(22, 0)
    val isZero = exp === 0.U && frac === 0.U
    val isInf = exp === 255.U && frac === 0.U
    val isNaN = exp === 255.U && frac =/= 0.U
    val isNegInf = sign && isInf
    val isSub = exp === 0.U && frac =/= 0.U
    val negativeFinite = sign && !isZero && !isInf && !isNaN
    val lz = PriorityEncoder(frac.asBools.reverse)
    val fracNorm = (frac << (lz + 1.U))(23, 0)
    val mFrac = Mux(isSub, fracNorm(22, 0), frac)
    val eNormal = exp.asSInt - 127.S
    val eSub = (-127).S(32.W) - lz.pad(32).asSInt
    val e = Mux(isSub, eSub, eNormal).pad(32)
    val idx = mFrac(22, 13)
    val r = mFrac(12, 0)
    val base = log2Table(idx.pad(11))
    val next = log2Table((idx + 1.U).pad(11))
    val delta = next - base
    val p = base + ((delta * r) >> 13)
    val log2m = fixedQ23ToFp32(p)
    val sum = addFp32(intToFp32(e), log2m)
    val negInf = "hff800000".U(32.W)
    val nan = "h7fc00000".U(32.W)
    val nanOut = Mux(isNaN, x, Mux(isNegInf, nan, sum))
    Mux(isNaN || isNegInf, nanOut, Mux(isInf, x, Mux(isZero, negInf, Mux(negativeFinite, nan, sum))))
  }

  val sinTable = VecInit((0 to 1024).map { i =>
    BigInt((Math.sin(2.0 * Math.PI * i.toDouble / 1024.0) * 8388608.0).round).S(27.W)
  })
  val cosTable = VecInit((0 to 1024).map { i =>
    BigInt((Math.cos(2.0 * Math.PI * i.toDouble / 1024.0) * 8388608.0).round).S(27.W)
  })
  def mulFp32(a: UInt, b: UInt): UInt = {
    val m = Module(new MulRecFN(8, 24))
    m.io.a := recFNFromFN(8, 24, a)
    m.io.b := recFNFromFN(8, 24, b)
    m.io.roundingMode := round_near_even
    m.io.detectTininess := false.B
    fNFromRecFN(8, 24, m.io.out)
  }
  def roundFp32Integral(x: UInt, mode: UInt): UInt = {
    val sign = x(31)
    val exp = x(30, 23)
    val frac = x(22, 0)
    val sig = Cat(1.U(1.W), frac)
    val shift = 150.U(9.W) - Cat(0.U(1.W), exp)
    val shiftClamped = Mux(shift > 24.U, 24.U(5.W), shift(4, 0))
    val intPart = sig >> shiftClamped
    val rem = sig - (intPart << shiftClamped)(23, 0)
    val half = Mux(shift >= 25.U, 1.U(25.W) << 24, 1.U(25.W) << (shift(4, 0) - 1.U))
    val rem25 = Cat(0.U(1.W), rem)
    val roundEven = (rem25 > half) || ((rem25 === half) && intPart(0))
    val roundDown = rem =/= 0.U
    val roundUpByMode = Mux(mode === 3.U, false.B,
      Mux(mode === 1.U, roundEven,
        Mux(mode === 0.U, sign && roundDown, !sign && roundDown)))
    val q = Cat(0.U(1.W), intPart) + roundUpByMode
    val msb = 24.U - PriorityEncoder(q.asBools.reverse)
    val normShift = Mux(msb <= 23.U, 23.U - msb, 0.U)
    val sigOut = Mux(msb >= 24.U, q >> 1, (q << normShift)(23, 0))
    val expOut = 127.U(8.W) + msb
    val zero = q === 0.U
    val rounded = Cat(sign, expOut(7, 0), sigOut(22, 0))
    val returnInput = exp === 255.U || (exp === 0.U && frac === 0.U) || exp >= 150.U
    Mux(returnInput, x, Mux(zero, Cat(sign, 0.U(31.W)), rounded))
  }
  def fracToQ23(f: UInt): UInt = {
    val exp = f(30, 23)
    val sig = Cat(1.U(1.W), f(22, 0))
    Mux(exp === 0.U, 0.U, Mux(exp >= 127.U, sig, sig >> (127.U - exp)))
  }
  def trigFp32(x: UInt, isCos: Bool): UInt = {
    val sign = x(31)
    val exp = x(30, 23)
    val frac = x(22, 0)
    val isZero = exp === 0.U && frac === 0.U
    val isInf = exp === 255.U && frac === 0.U
    val isNaN = exp === 255.U && frac =/= 0.U
    val inv2pi = "h3e22f983".U(32.W)
    val y = mulFp32(x, inv2pi)
    val n = roundFp32Integral(y, 0.U)
    val f = subFp32(y, n)
    val fQ = fracToQ23(f)
    val idx = fQ(23, 13)
    val r = fQ(12, 0)
    val base = Mux(isCos, cosTable(idx.pad(11)), sinTable(idx.pad(11)))
    val next = Mux(isCos, cosTable((idx + 1.U).pad(11)), sinTable((idx + 1.U).pad(11)))
    val delta = next - base
    val p = base + ((delta * r.pad(14).asSInt) >> 13)
    val out = ldexpFp32(intToFp32(p.pad(32)), (-23).S(34.W), false.B)
    val signedZero = Cat(sign, 0.U(31.W))
    val zeroOut = Mux(isCos, "h3f800000".U(32.W), signedZero)
    Mux(isNaN, x, Mux(isInf, "h7fc00000".U(32.W), Mux(isZero, zeroOut, out)))
  }

  val tanhTable = VecInit((0 to 1024).map { i =>
    BigInt((Math.tanh(8.0 * i.toDouble / 1024.0) * 8388608.0).round).S(27.W)
  })
  def tanhFp32(x: UInt): UInt = {
    val sign = x(31)
    val exp = x(30, 23)
    val frac = x(22, 0)
    val isZero = exp === 0.U && frac === 0.U
    val isInf = exp === 255.U && frac === 0.U
    val isNaN = exp === 255.U && frac =/= 0.U
    val ax = Cat(0.U(1.W), x(30, 0))
    val y = ldexpFp32(ax, (-3).S(34.W), false.B)
    val q = fracToQ23(y)
    val idx = q(23, 13)
    val r = q(12, 0)
    val base = tanhTable(idx.pad(11))
    val next = tanhTable((idx + 1.U).pad(11))
    val delta = next - base
    val p = base + ((delta * r.pad(14).asSInt) >> 13)
    val mag = ldexpFp32(intToFp32(p.pad(32)), (-23).S(34.W), false.B)
    val signed = Cat(sign, mag(30, 0))
    val one = Mux(sign, "hbf800000".U(32.W), "h3f800000".U(32.W))
    val zeroOut = Cat(sign, 0.U(31.W))
    val finite = Mux(exp >= 130.U, one, signed)
    Mux(isNaN, x, Mux(isInf, one, Mux(isZero, zeroOut, finite)))
  }

  val mDataVec = mDataReg.asTypeOf(Vec(16, UInt(32.W)))
  val mDataBVec = mDataBReg.asTypeOf(Vec(16, UInt(32.W)))
  val x = mDataVec(elem)
  val y = mDataBVec(elem)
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
    state := Mux(errorNow, doneState, Mux(isMexp2Now, exp2State, Mux(isMlog2Now || isDerived, log2State, Mux(isTrig, trigState, Mux(isMtanhNow, tanhState, issue)))))
    elem := 0.U
    phase := 0.U
    buf := VecInit(Seq.fill(16)(0.U(32.W)))
    mDataReg := io.mData
    mDataBReg := io.mDataB
    scalarReg := io.scalar(31, 0)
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

  when(state === exp2State) {
    buf(elem) := exp2Fp32(x)
    when(elem === 15.U) {
      state := doneState
    }.otherwise {
      elem := elem + 1.U
    }
  }

  when(state === log2State) {
    val source = Mux(isXDerived, y, x)
    val logArg = Mux(isMlog2Now, x, Cat(0.U(1.W), source(30, 0)))
    val other = Mux(isXDerived, scalarReg, y)
    val logTerm = log2Fp32(logArg)
    val res = Mux(isMlog2Now, logTerm,
      Mux(isMlog2SubNow, subFp32(logTerm, other), subFp32(other, logTerm)))
    buf(elem) := res
    when(elem === 15.U) {
      state := doneState
    }.otherwise {
      elem := elem + 1.U
    }
  }

  when(state === trigState) {
    buf(elem) := trigFp32(x, isMcosNow)
    when(elem === 15.U) {
      state := doneState
    }.otherwise {
      elem := elem + 1.U
    }
  }

  when(state === tanhState) {
    buf(elem) := tanhFp32(x)
    when(elem === 15.U) {
      state := doneState
    }.otherwise {
      elem := elem + 1.U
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
