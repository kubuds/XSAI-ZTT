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

/** First execution slice for Ztt v0.6.
  *
  * Supported 1D: madd.ew, madd.ew.x, msub.ew, msub.ew.x.
  * Supported 2D: mmulacc.2d, mmulaccneg.2d, mmulatacc.2d, mmulataccneg.2d,
  *               mmulbtacc.2d, mmulbtaccneg.2d.
  * Datatypes: signed/unsigned 32-bit integers.  The 2D instructions use the
  * full 4x4 square (N_sq=1 for int32 at UDS=32).  Unsupported tuples set UN and
  * do not write a destination register.
  */
class ZttExec(val p: ZttParams = ZttParams()) extends Module {
  val io = IO(new Bundle {
    val instr = Input(UInt(32.W))
    val rs1 = Input(UInt(64.W))
    val rs2 = Input(UInt(64.W))
    val owned = Input(Bool())
    val mData0 = Input(UInt(p.mWidth.W))
    val mData1 = Input(UInt(p.mWidth.W))
    val mData2 = Input(UInt(p.mWidth.W))
    val accData = Input(UInt(p.accWidth.W))
    val md0 = Input(UInt(32.W))
    val md1 = Input(UInt(32.W))
    val md2 = Input(UInt(32.W))
    val adType = Input(UInt(32.W))
    val amestype = Input(UInt(32.W))

    val mReadAddr0 = Output(UInt(p.mIdxWidth.W))
    val mReadAddr1 = Output(UInt(p.mIdxWidth.W))
    val mReadAddr2 = Output(UInt(p.mIdxWidth.W))
    val mdReadAddr0 = Output(UInt(p.mIdxWidth.W))
    val mdReadAddr1 = Output(UInt(p.mIdxWidth.W))
    val mdReadAddr2 = Output(UInt(p.mIdxWidth.W))
    val accReadAddr = Output(UInt(p.accIdxWidth.W))
    val mWriteEn = Output(Bool())
    val mWriteAddr = Output(UInt(p.mIdxWidth.W))
    val mWriteData = Output(UInt(p.mWidth.W))
    val mWriteEn1 = Output(Bool())
    val mWriteAddr1 = Output(UInt(p.mIdxWidth.W))
    val mWriteData1 = Output(UInt(p.mWidth.W))
    val accWen = Output(Bool())
    val accAddr = Output(UInt(p.accIdxWidth.W))
    val accWriteData = Output(UInt(p.accWidth.W))
    val mUnSet = Output(Bool())
    val illegal = Output(Bool())
    val op = Output(UInt(8.W))
    val gprWen = Output(Bool())
    val gprAddr = Output(UInt(5.W))
    val gprData = Output(UInt(64.W))
  })

  val decoder = Module(new ZttDecoder)
  decoder.io.instr := io.instr
  io.op := decoder.io.op

  val md = io.instr(11, 7)
  val ms1 = io.instr(19, 15)
  val ms2 = io.instr(24, 20)
  val accIdx = io.instr(11, 7)

  val isMadd = decoder.io.op === ZttOp.maddEw
  val isMaddX = decoder.io.op === ZttOp.maddEwX
  val isMsub = decoder.io.op === ZttOp.msubEw
  val isMsubX = decoder.io.op === ZttOp.msubEwX
  val isScalar = isMaddX || isMsubX
  val isSub = isMsub || isMsubX
  val is1D = isMadd || isMaddX || isMsub || isMsubX

  val isAnd = decoder.io.op === ZttOp.mandEw || decoder.io.op === ZttOp.mandEwX
  val isAndNot = decoder.io.op === ZttOp.mandnotEw || decoder.io.op === ZttOp.mandnotEwX
  val isOr = decoder.io.op === ZttOp.morEw || decoder.io.op === ZttOp.morEwX
  val isOrNot = decoder.io.op === ZttOp.mornotEw || decoder.io.op === ZttOp.mornotEwX
  val isXor = decoder.io.op === ZttOp.mxorEw || decoder.io.op === ZttOp.mxorEwX
  val isSll = decoder.io.op === ZttOp.msllEw || decoder.io.op === ZttOp.msllEwX
  val isSra = decoder.io.op === ZttOp.msraEw || decoder.io.op === ZttOp.msraEwX
  val isSrl = decoder.io.op === ZttOp.msrlEw || decoder.io.op === ZttOp.msrlEwX
  val isX = decoder.io.op === ZttOp.mandEwX || decoder.io.op === ZttOp.mandnotEwX ||
    decoder.io.op === ZttOp.morEwX || decoder.io.op === ZttOp.mornotEwX ||
    decoder.io.op === ZttOp.mxorEwX || decoder.io.op === ZttOp.msllEwX ||
    decoder.io.op === ZttOp.msraEwX || decoder.io.op === ZttOp.msrlEwX
  val isShift = isSll || isSra || isSrl
  val isBitwise = isAnd || isAndNot || isOr || isOrNot || isXor || isShift
  val isMmulacc = decoder.io.op === ZttOp.mmulacc2d
  val isMmulaccNeg = decoder.io.op === ZttOp.mmulaccneg2d
  val isMmulat = decoder.io.op === ZttOp.mmulatacc2d
  val isMmulatNeg = decoder.io.op === ZttOp.mmulataccneg2d
  val isMmulbt = decoder.io.op === ZttOp.mmulbtacc2d
  val isMmulbtNeg = decoder.io.op === ZttOp.mmulbtaccneg2d
  val is2D = isMmulacc || isMmulaccNeg || isMmulat || isMmulatNeg || isMmulbt || isMmulbtNeg

  val isCmpge = decoder.io.op === ZttOp.mcmpgeEw || decoder.io.op === ZttOp.mcmpgeEwX
  val isCmplt = decoder.io.op === ZttOp.mcmpltEw || decoder.io.op === ZttOp.mcmpltEwX
  val isCmpX = decoder.io.op === ZttOp.mcmpgeEwX || decoder.io.op === ZttOp.mcmpltEwX
  val isMcmovge = decoder.io.op === ZttOp.mcmovgeEw
  val isMcmovlt = decoder.io.op === ZttOp.mcmovltEw
  val isMselge = decoder.io.op === ZttOp.mselgeEw
  val isMsellt = decoder.io.op === ZttOp.mselltEw
  val isCompare = isCmpge || isCmplt || isMcmovge || isMcmovlt || isMselge || isMsellt
  val isCmpMove = isMcmovge || isMcmovlt || isMselge || isMsellt

  val isMmovAM = decoder.io.op === ZttOp.mmovAM
  val isMmovMA = decoder.io.op === ZttOp.mmovMA
  val isMmovMM = decoder.io.op === ZttOp.mmovMM
  val isMrowid = decoder.io.op === ZttOp.mrowidEw
  val isMcolid = decoder.io.op === ZttOp.mcolidEw
  val isMzeroM = decoder.io.op === ZttOp.mzero2dM
  val isMzeroAcc = decoder.io.op === ZttOp.mzero2dAcc
  val isState = isMmovAM || isMmovMA || isMmovMM || isMrowid || isMcolid || isMzeroM || isMzeroAcc
  val isAbs = decoder.io.op === ZttOp.mabsEw
  val isAbsDiff = decoder.io.op === ZttOp.mabsdiffEw || decoder.io.op === ZttOp.mabsdiffEwX
  val isMean = decoder.io.op === ZttOp.mmeanEw || decoder.io.op === ZttOp.mmeanEwX
  val isHdiff = decoder.io.op === ZttOp.mhdiffEw || decoder.io.op === ZttOp.mhdiffEwX
  val isMax = decoder.io.op === ZttOp.mmaxEw || decoder.io.op === ZttOp.mmaxEwX
  val isMin = decoder.io.op === ZttOp.mminEw || decoder.io.op === ZttOp.mminEwX
  val isMul = decoder.io.op === ZttOp.mmulEw || decoder.io.op === ZttOp.mmulEwX
  val isMulNeg = decoder.io.op === ZttOp.mmulnegEw || decoder.io.op === ZttOp.mmulnegEwX
  val isMulAcc = decoder.io.op === ZttOp.mmulaccEw || decoder.io.op === ZttOp.mmulaccEwX
  val isMulAccNeg = decoder.io.op === ZttOp.mmulaccnegEw || decoder.io.op === ZttOp.mmulaccnegEwX
  val isMulAdd = decoder.io.op === ZttOp.mmuladdEw || decoder.io.op === ZttOp.mmuladdEwX
  val isMulSub = decoder.io.op === ZttOp.mmulsubEw || decoder.io.op === ZttOp.mmulsubEwX
  val isArithX = decoder.io.op === ZttOp.mabsdiffEwX || decoder.io.op === ZttOp.mmeanEwX ||
    decoder.io.op === ZttOp.mhdiffEwX || decoder.io.op === ZttOp.mmaxEwX ||
    decoder.io.op === ZttOp.mminEwX || decoder.io.op === ZttOp.mmulEwX ||
    decoder.io.op === ZttOp.mmulnegEwX || decoder.io.op === ZttOp.mmulaccEwX ||
    decoder.io.op === ZttOp.mmulaccnegEwX || decoder.io.op === ZttOp.mmuladdEwX ||
    decoder.io.op === ZttOp.mmulsubEwX
  val isArith = isAbs || isAbsDiff || isMean || isHdiff || isMax || isMin || isMul ||
    isMulNeg || isMulAcc || isMulAccNeg || isMulAdd || isMulSub
  val isArithWithB = isAbsDiff || isMean || isHdiff || isMax || isMin || isMul ||
    isMulNeg || isMulAcc || isMulAccNeg || isMulAdd || isMulSub

  val isPrefixAddCol = decoder.io.op === ZttOp.mprefixaddCol
  val isPrefixAddRow = decoder.io.op === ZttOp.mprefixaddRow
  val isPrefixMaxCol = decoder.io.op === ZttOp.mprefixmaxCol
  val isPrefixMaxRow = decoder.io.op === ZttOp.mprefixmaxRow
  val isReduceAddCol = decoder.io.op === ZttOp.mreduceaddCol
  val isReduceAddRow = decoder.io.op === ZttOp.mreduceaddRow
  val isReduceMaxCol = decoder.io.op === ZttOp.mreducemaxCol
  val isReduceMaxRow = decoder.io.op === ZttOp.mreducemaxRow
  val isReduceMinCol = decoder.io.op === ZttOp.mreduceminCol
  val isReduceMinRow = decoder.io.op === ZttOp.mreduceminRow
  val isReduce = isPrefixAddCol || isPrefixAddRow || isPrefixMaxCol || isPrefixMaxRow ||
    isReduceAddCol || isReduceAddRow || isReduceMaxCol || isReduceMaxRow ||
    isReduceMinCol || isReduceMinRow

  val isColBcast = decoder.io.op === ZttOp.mcolbcastEwX
  val isRowBcast = decoder.io.op === ZttOp.mrowbcastEwX
  val isColShift = decoder.io.op === ZttOp.mcolshiftEwX
  val isRowShift = decoder.io.op === ZttOp.mrowshiftEwX
  val isPermBcast = isColBcast || isRowBcast
  val isPermShift = isColShift || isRowShift
  val isPerm = isPermBcast || isPermShift

  val isColGather = decoder.io.op === ZttOp.mcolgatherEw
  val isRowGather = decoder.io.op === ZttOp.mrowgatherEw
  val isColScatAdd = decoder.io.op === ZttOp.mcolscataddEw
  val isColScatMax = decoder.io.op === ZttOp.mcolscatmaxEw
  val isRowScatAdd = decoder.io.op === ZttOp.mrowscataddEw
  val isRowScatMax = decoder.io.op === ZttOp.mrowscatmaxEw
  val isGather = isColGather || isRowGather
  val isScatter = isColScatAdd || isColScatMax || isRowScatAdd || isRowScatMax
  val isColScatter = isColScatAdd || isColScatMax
  val isScatAdd = isColScatAdd || isRowScatAdd
  val isScatMax = isColScatMax || isRowScatMax
  val isPerm2 = isGather || isScatter

  val isColZip = decoder.io.op === ZttOp.mcolzipEw
  val isColUnzip = decoder.io.op === ZttOp.mcolunzipEw
  val isRowZip = decoder.io.op === ZttOp.mrowzipEw
  val isRowUnzip = decoder.io.op === ZttOp.mrowunzipEw
  val isZip = isColZip || isColUnzip || isRowZip || isRowUnzip

  val isMbcast = decoder.io.op === ZttOp.mbcastMX
  val isMconv = decoder.io.op === ZttOp.mconvEw
  val isMmove8MX = decoder.io.op === ZttOp.mmove8MX
  val isMmove16MX = decoder.io.op === ZttOp.mmove16MX
  val isMmove32MX = decoder.io.op === ZttOp.mmove32MX
  val isMmove64MX = decoder.io.op === ZttOp.mmove64MX
  val isMmove8XM = decoder.io.op === ZttOp.mmove8XM
  val isMmove16XM = decoder.io.op === ZttOp.mmove16XM
  val isMmove32XM = decoder.io.op === ZttOp.mmove32XM
  val isMmove64XM = decoder.io.op === ZttOp.mmove64XM
  val isMmoveMX = isMmove8MX || isMmove16MX || isMmove32MX || isMmove64MX
  val isMmoveXM = isMmove8XM || isMmove16XM || isMmove32XM || isMmove64XM
  val isMmove = isMmoveMX || isMmoveXM
  val isMove = isMmove || isMbcast || isMconv

  val isFrintm = decoder.io.op === ZttOp.mfrintmEw
  val isFrintn = decoder.io.op === ZttOp.mfrintnEw
  val isFrintp = decoder.io.op === ZttOp.mfrintpEw
  val isFrintz = decoder.io.op === ZttOp.mfrintzEw
  val isFrint = isFrintm || isFrintn || isFrintp || isFrintz

  val isLdexp = decoder.io.op === ZttOp.mldexpEw || decoder.io.op === ZttOp.mldexpEwX
  val isLdexpX = decoder.io.op === ZttOp.mldexpEwX
  val isRdexp = decoder.io.op === ZttOp.mrdexpEw
  val isScale = isLdexp || isRdexp
  val isLdexpAcc = decoder.io.op === ZttOp.mldexpaccEw || decoder.io.op === ZttOp.mldexpaccEwX
  val isLdexpAccX = decoder.io.op === ZttOp.mldexpaccEwX
  val isRdexpAcc = decoder.io.op === ZttOp.mrdexpaccEw
  val isScaleAcc = isLdexpAcc || isRdexpAcc
  val isPack = decoder.io.op === ZttOp.mpackEwX
  val isUnpack = decoder.io.op === ZttOp.munpackEwX
  val isPackUnpack = isPack || isUnpack

  val transA = isMmulat || isMmulatNeg
  val transB = isMmulbt || isMmulbtNeg
  val neg = isMmulaccNeg || isMmulatNeg || isMmulbtNeg
  val implemented = is1D || is2D || isBitwise || isCompare || isState || isArith || isReduce || isPerm || isPerm2 || isZip || isMove || isFrint || isScale || isScaleAcc || isPackUnpack

  val mSrc1M = (is1D && !isScalar) || (isBitwise && !isX) ||
    (isCompare && !isCmpX) || is2D || isMmovAM || isMmovMM || (isArith && !isArithX) || isReduce || isPerm2 || isZip || isMconv || isFrint || (isScale && !isLdexpX) || (isScaleAcc && !isLdexpAccX)
  val mSrc2M = is1D || isBitwise || isCompare || is2D || isArithWithB || isPerm || isPerm2 || isZip || isMmoveXM || isScale || isScaleAcc || isPackUnpack
  val mDestM = is1D || isBitwise || isCompare || isMmovMA || isMmovMM ||
    isMrowid || isMcolid || isMzeroM || isArith || isReduce || isPerm || isPerm2 || isMmoveMX || isMbcast || isMconv || isFrint || isScale || isScaleAcc || isPackUnpack
  val accDest = is2D || isMmovAM || isMzeroAcc
  val accSrc = isMmovMA
  val permIndexInvalid = isPermBcast && (io.rs1(31, 0) >= p.n.U)
  val zipIndexInvalid = isZip && (ms1 === ms2)
  // mmove*.x.m encodes its M source in field[19:15] and its GPR position in
  // field[24:20].  Its generic source-1 port is the position value, not an M
  // index, so use the instruction field explicitly for the range check.
  val mSrc2Idx = Mux(isMmoveXM, ms1, ms2)
  val indexInvalid =
    (mSrc1M && ms1 >= p.numM.U) ||
    (mSrc2M && mSrc2Idx >= p.numM.U) ||
    (mDestM && md >= p.numM.U) ||
    (accDest && md >= p.numAcc.U) ||
    (accSrc && ms1 >= p.numAcc.U) || permIndexInvalid || zipIndexInvalid

  // 1D type tuple: M destination, M or scalar sources.
  val destOk1D = ZttType.isInt32(io.md0)
  val srcTypeOk1D = Mux(
    isScalar,
    ZttType.isInt32(io.md2) && ZttType.isInt32(io.amestype),
    ZttType.isInt32(io.md1) && ZttType.isInt32(io.md2)
  )
  val typesOk1D = destOk1D && srcTypeOk1D

  // 2D type tuple: Acc destination and two M sources.  ztt 0.6's standard
  // integer product is defined by the operand datatypes; this prototype
  // requires the exact same 32-bit descriptor on all three registers.
  val same2DType = (io.md1 === io.md2) && (io.md1 === io.adType)
  val typesOk2D = ZttType.isInt32(io.md1) && ZttType.isInt32(io.md2) &&
    ZttType.isInt32(io.adType) && same2DType
  val bitAType = Mux(isX && !isShift, io.amestype, Mux(isX && isShift, io.md2, io.md1))
  val bitSignedOk = !isSra || ZttType.isSigned(bitAType)
  val typesOkBit = ZttType.isInt32(io.md0) && ZttType.isInt32(io.md2) &&
    ZttType.isInt32(bitAType) && bitSignedOk
  val cmpAType = Mux(isCmpX, io.amestype, io.md1)
  val cmpSigned = ZttType.isSigned(cmpAType)
  val typesOkCmp = ZttType.isInt32(io.md0) && ZttType.isInt32(io.md2) &&
    ZttType.isInt32(cmpAType) && (!isCmpMove || (io.md2 === io.md0))
  val typesOkState = MuxCase(false.B, Seq(
    isMmovAM -> (ZttType.isInt32(io.md1) && ZttType.isInt32(io.adType) && io.md1 === io.adType),
    isMmovMA -> (ZttType.isInt32(io.md0) && ZttType.isInt32(io.adType) && io.md0 === io.adType),
    isMmovMM -> (ZttType.isInt32(io.md0) && ZttType.isInt32(io.md1) && io.md0 === io.md1),
    (isMrowid || isMcolid || isMzeroM) -> ZttType.isInt32(io.md0),
    isMzeroAcc -> ZttType.isInt32(io.adType)
  ))
  val arithAType = Mux(isArithX, io.amestype, io.md1)
  val typesOkArith = Mux(
    isAbs,
    ZttType.isInt32(io.md0) && ZttType.isInt32(io.md1) && io.md0 === io.md1,
    ZttType.isInt32(io.md0) && ZttType.isInt32(io.md2) && ZttType.isInt32(arithAType) &&
      io.md0 === io.md2 && io.md0 === arithAType
  )
  val typesOkReduce = ZttType.isInt32(io.md0) && ZttType.isInt32(io.md1) && io.md0 === io.md1
  val typesOkPerm = ZttType.isInt32(io.md0) && ZttType.isInt32(io.md2) && io.md0 === io.md2
  val typesOkPerm2 = ZttType.isInt32(io.md0) && ZttType.isInt32(io.md1) &&
    ZttType.isInt32(io.md2) && io.md0 === io.md1
  val typesOkZip = ZttType.isInt32(io.md1) && ZttType.isInt32(io.md2) && io.md1 === io.md2
  val typesOkFrint = ZttType.isFP32(io.md0) && ZttType.isFP32(io.md1) && io.md0 === io.md1
  val typesOkScale = Mux(isLdexpX,
    ZttType.isFP32(io.md0) && ZttType.isFP32(io.md2),
    ZttType.isFP32(io.md0) && ZttType.isFP32(io.md1) && ZttType.isInt32(io.md2))
  val typesOkScaleAcc = Mux(isLdexpAccX,
    ZttType.isFP32(io.md0) && ZttType.isFP32(io.md2),
    ZttType.isFP32(io.md0) && ZttType.isFP32(io.md1) && ZttType.isInt32(io.md2))
  val typesOkPack = Mux(isPack,
    (ZttType.isInt8(io.md0) || ZttType.isInt16(io.md0)) && ZttType.isInt32(io.md2) &&
      io.md0(30) === io.md2(30),
    ZttType.isInt32(io.md0) && (ZttType.isInt8(io.md2) || ZttType.isInt16(io.md2)) &&
      io.md0(30) === io.md2(30))
  val typesOkMove = Mux(isMbcast,
    ZttType.isInt32(io.md0) && ZttType.isInt32(io.rs2(31, 0)) && io.md0 === io.rs2(31, 0),
    Mux(isMconv,
      ZttType.isInt32(io.md0) && ZttType.isInt32(io.md1) && io.md0 === io.md1,
      true.B))
  val supportedTuple = implemented && Mux(is2D, typesOk2D, Mux(isState, typesOkState,
    Mux(isCompare, typesOkCmp, Mux(isBitwise, typesOkBit,
      Mux(isArith, typesOkArith, Mux(isReduce, typesOkReduce,
        Mux(isPerm, typesOkPerm, Mux(isPerm2, typesOkPerm2,
          Mux(isZip, typesOkZip, Mux(isMove, typesOkMove, Mux(isFrint, typesOkFrint,
            Mux(isScale, typesOkScale, Mux(isScaleAcc, typesOkScaleAcc,
              Mux(isPackUnpack, typesOkPack, typesOk1D))))))))))))))

  // ----- 1D elementwise -----
  val aVec = io.mData0.asTypeOf(Vec(16, UInt(32.W)))
  val bVec = io.mData1.asTypeOf(Vec(16, UInt(32.W)))
  val scalar = io.rs1(31, 0)
  val result1D = VecInit((0 until 16).map { i =>
    val a = Mux(isScalar, scalar, aVec(i))
    val r = Mux(isSub, bVec(i) - a, a + bVec(i))
    r(31, 0)
  })

  // ----- 2D matrix multiply (4x4, int32/uint32, N_sq=1) -----
  val cVec = io.accData.asTypeOf(Vec(16, UInt(32.W)))
  val signed = ZttType.isSigned(io.adType)
  def mul32(a: UInt, b: UInt): UInt = {
    val sp = a.asSInt * b.asSInt
    val up = a * b
    Mux(signed, sp.asUInt, up)
  }
  val result2D = VecInit(for (i <- 0 until 4; j <- 0 until 4) yield {
    val products = (0 until 4).map { q =>
      val av = Mux(transA, aVec(q * 4 + i), aVec(i * 4 + q))
      val bv = Mux(transB, bVec(j * 4 + q), bVec(q * 4 + j))
      mul32(av, bv)
    }
    val c = cVec(i * 4 + j)
    val cExt = Mux(signed, Cat(Fill(32, c(31)), c), Cat(0.U(32.W), c))
    val sum = products.reduce(_ + _)
    val r = Mux(neg, cExt - sum, cExt + sum)
    r(31, 0)
  })

  val aCmpVec = io.mData0.asTypeOf(Vec(16, UInt(32.W)))
  val oldDVec = io.mData2.asTypeOf(Vec(16, UInt(32.W)))
  val resultCmp = VecInit((0 until 16).map { i =>
    val a = Mux(isCmpX, scalar, aCmpVec(i))
    val b = bVec(i)
    val geAB = Mux(cmpSigned, a.asSInt >= b.asSInt, a >= b)
    val ltAB = Mux(cmpSigned, a.asSInt < b.asSInt, a < b)
    val geZero = Mux(cmpSigned, a.asSInt >= 0.S, true.B)
    val ltZero = Mux(cmpSigned, a.asSInt < 0.S, false.B)
    val ge = Mux(isCmpMove, geZero, geAB)
    val lt = Mux(isCmpMove, ltZero, ltAB)
    val cond = Mux(isCmpge || isMcmovge || isMselge, ge, lt)
    val moveRes = Mux(
      isMcmovge || isMcmovlt,
      Mux(cond, b, oldDVec(i)),
      Mux(cond, b, 0.U)
    )
    val cmpRes = Mux(cond, "hffffffff".U(32.W), 0.U)
    Mux(isCmpMove, moveRes, cmpRes)
  })

  val rowIdVec = VecInit((0 until 16).map(i => (i / p.n).U(32.W)))
  val colIdVec = VecInit((0 until 16).map(i => (i % p.n).U(32.W)))

  val resultBit = VecInit((0 until 16).map { i =>
    val aBit = Mux(isX && !isShift, scalar, Mux(isX && isShift, bVec(i), aVec(i)))
    val shift = Mux(isX, scalar, bVec(i))
    val sh = shift(4, 0)
    val bitRes = MuxCase(aBit & bVec(i), Seq(
      isAnd -> (aBit & bVec(i)),
      isAndNot -> (aBit & ~bVec(i)),
      isOr -> (aBit | bVec(i)),
      isOrNot -> (aBit | ~bVec(i)),
      isXor -> (aBit ^ bVec(i)),
      isSll -> (aBit << sh),
      isSra -> (aBit.asSInt >> sh).asUInt,
      isSrl -> (aBit >> sh)
    ))
    bitRes(31, 0)
  })

  val signedArith = ZttType.isSigned(io.md0)
  val signedRed = ZttType.isSigned(io.md0)
  def ext32(x: UInt, signed: Bool): UInt =
    Mux(signed, Cat(Fill(32, x(31)), x), Cat(0.U(32.W), x))
  def abs64(x: UInt): UInt = Mux(x.asSInt < 0.S, 0.U(64.W) - x, x)
  def roundDiv2(v: SInt, mode: UInt): UInt = {
    val q = (v >> 1).asUInt
    val rr = v(0).asUInt
    val rne = (v(0) && v(1)).asUInt
    val out = MuxCase(q, Seq(
      (mode === 0.U) -> (q + rr),
      (mode === 1.U) -> (q + rne),
      (mode === 2.U) -> q,
      (mode === 3.U) -> (q | rr)
    ))
    out(31, 0)
  }

  def max2Red(x: UInt, y: UInt): UInt = Mux(signedRed, Mux(x.asSInt >= y.asSInt, x, y), Mux(x >= y, x, y))
  def min2Red(x: UInt, y: UInt): UInt = Mux(signedRed, Mux(x.asSInt <= y.asSInt, x, y), Mux(x <= y, x, y))
  def max2Perm(x: UInt, y: UInt, signed: Bool): UInt =
    Mux(signed, Mux(x.asSInt >= y.asSInt, x, y), Mux(x >= y, x, y))
  val signedPerm = ZttType.isSigned(io.md0)
  def roundFp32Integral(x: UInt, mode: UInt): UInt = {
    val sign = x(31)
    val exp = x(30, 23)
    val frac = x(22, 0)
    val sig = Cat(1.U(1.W), frac)
    val shift = 150.U(9.W) - Cat(0.U(1.W), exp)
    val shiftClamped = Mux(shift > 24.U, 24.U(9.W), shift)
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
  val mode = Mux(isFrintm, 0.U, Mux(isFrintn, 1.U, Mux(isFrintp, 2.U, 3.U)))
  val resultFrint = VecInit((0 until 16).map { i =>
    roundFp32Integral(aVec(i), mode)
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
  val resultScale = VecInit((0 until 16).map { i =>
    val av = aVec(i)
    val bv = Mux(isLdexpX, Cat(Fill(2, io.rs1(31)), io.rs1(31, 0)).asSInt, bVec(i).asSInt)
    ldexpFp32(av, bv, isRdexp)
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
  val resultScaleAcc = VecInit((0 until 16).map { i =>
    val bv = Mux(isLdexpAccX, Cat(Fill(2, io.rs1(31)), io.rs1(31, 0)).asSInt, bVec(i).asSInt)
    val scaled = ldexpFp32(aVec(i), bv, isRdexpAcc)
    addFp32(scaled, oldDVec(i))
  })

  val packSrc = io.mData0.asTypeOf(Vec(16, UInt(32.W)))
  val unpackSrc8 = io.mData0.asTypeOf(Vec(64, UInt(8.W)))
  val unpackSrc16 = io.mData0.asTypeOf(Vec(32, UInt(16.W)))
  val packOld8 = io.mData2.asTypeOf(Vec(64, UInt(8.W)))
  val packNew8 = Wire(Vec(64, UInt(8.W)))
  packNew8 := packOld8
  val slot8 = io.rs1(1, 0)
  for (i <- 0 until 16) {
    packNew8(Cat(slot8, i.U(4.W))) := packSrc(i)(7, 0)
  }
  val packOld16 = io.mData2.asTypeOf(Vec(32, UInt(16.W)))
  val packNew16 = Wire(Vec(32, UInt(16.W)))
  packNew16 := packOld16
  val slot16 = io.rs1(0, 0)
  for (i <- 0 until 16) {
    packNew16(Cat(slot16, i.U(4.W))) := packSrc(i)(15, 0)
  }
  val unpackRes8 = VecInit((0 until 16).map { i =>
    val b = unpackSrc8(Cat(slot8, i.U(4.W)))
    Mux(io.md2(30), Cat(Fill(24, b(7)), b), Cat(0.U(24.W), b))
  })
  val unpackRes16 = VecInit((0 until 16).map { i =>
    val h = unpackSrc16(Cat(slot16, i.U(4.W)))
    Mux(io.md2(30), Cat(Fill(16, h(15)), h), Cat(0.U(16.W), h))
  })
  val resultPack = MuxCase(0.U(p.mWidth.W), Seq(
    isPack -> Mux(ZttType.isInt8(io.md0), packNew8.asUInt, packNew16.asUInt),
    isUnpack -> Mux(ZttType.isInt8(io.md2), unpackRes8.asUInt, unpackRes16.asUInt)
  ))

  val oldM8 = io.mData2.asTypeOf(Vec(64, UInt(8.W)))
  val newM8 = Wire(Vec(64, UInt(8.W)))
  newM8 := oldM8
  newM8(io.rs1(5, 0)) := io.rs2(7, 0)
  val oldM16 = io.mData2.asTypeOf(Vec(32, UInt(16.W)))
  val newM16 = Wire(Vec(32, UInt(16.W)))
  newM16 := oldM16
  newM16(io.rs1(4, 0)) := io.rs2(15, 0)
  val oldM32 = io.mData2.asTypeOf(Vec(16, UInt(32.W)))
  val newM32 = Wire(Vec(16, UInt(32.W)))
  newM32 := oldM32
  newM32(io.rs1(3, 0)) := io.rs2(31, 0)
  val oldM64 = io.mData2.asTypeOf(Vec(8, UInt(64.W)))
  val newM64 = Wire(Vec(8, UInt(64.W)))
  newM64 := oldM64
  newM64(io.rs1(2, 0)) := io.rs2
  val srcM8 = io.mData0.asTypeOf(Vec(64, UInt(8.W)))
  val srcM16 = io.mData0.asTypeOf(Vec(32, UInt(16.W)))
  val srcM32 = io.mData0.asTypeOf(Vec(16, UInt(32.W)))
  val srcM64 = io.mData0.asTypeOf(Vec(8, UInt(64.W)))
  val moveResultM = MuxCase(0.U(p.mWidth.W), Seq(
    isMmove8MX -> newM8.asUInt,
    isMmove16MX -> newM16.asUInt,
    isMmove32MX -> newM32.asUInt,
    isMmove64MX -> newM64.asUInt,
    isMbcast -> VecInit(Seq.fill(16)(io.rs1(31, 0))).asUInt,
    isMconv -> io.mData0
  ))
  val moveResultGpr = MuxCase(0.U(64.W), Seq(
    isMmove8XM -> srcM8(io.rs1(5, 0)).pad(64),
    isMmove16XM -> srcM16(io.rs1(4, 0)).pad(64),
    isMmove32XM -> srcM32(io.rs1(3, 0)).pad(64),
    isMmove64XM -> srcM64(io.rs1(2, 0))
  ))

  val zipResult0 = VecInit((0 until 16).map { i =>
    val r = i / 4
    val c = i % 4
    val v = Mux(isColZip,
      (if (c % 2 == 0) aVec(r * 4 + c / 2) else bVec(r * 4 + (c - 1) / 2)),
      Mux(isRowZip,
        (if (r % 2 == 0) aVec((r / 2) * 4 + c) else bVec(((r - 1) / 2) * 4 + c)),
        Mux(isColUnzip,
          (if (c < 2) aVec(r * 4 + 2 * c) else bVec(r * 4 + 2 * (c - 2))),
          (if (r < 2) aVec(2 * r * 4 + c) else bVec(2 * (r - 2) * 4 + c)))))
    v
  })
  val zipResult1 = VecInit((0 until 16).map { i =>
    val r = i / 4
    val c = i % 4
    val v = Mux(isColZip,
      (if (c % 2 == 0) aVec(r * 4 + 2 + c / 2) else bVec(r * 4 + 2 + (c - 1) / 2)),
      Mux(isRowZip,
        (if (r % 2 == 0) aVec((2 + r / 2) * 4 + c) else bVec((2 + (r - 1) / 2) * 4 + c)),
        Mux(isColUnzip,
          (if (c < 2) aVec(r * 4 + 2 * c + 1) else bVec(r * 4 + 2 * (c - 2) + 1)),
          (if (r < 2) aVec((2 * r + 1) * 4 + c) else bVec((2 * (r - 2) + 1) * 4 + c)))))
    v
  })

  val gatherResult = VecInit((0 until 16).map { i =>
    val r = i / 4
    val c = i % 4
    val idx = bVec(i)(1, 0)
    Mux(isColGather, aVec(Cat(r.U(2.W), idx)), aVec(Cat(idx, c.U(2.W))))
  })
  val scatterResult = VecInit((0 until 16).map { d =>
    val dr = d / 4
    val dc = d % 4
    var v = oldDVec(d)
    for (k <- 0 until 16) {
      val sr = k / 4
      val sc = k % 4
      val idx = bVec(k)(1, 0)
      val hit = Mux(isColScatter, (sr.U === dr.U) && (idx === dc.U), (sc.U === dc.U) && (idx === dr.U))
      val cand = Mux(isScatAdd, (v + aVec(k))(31, 0), max2Perm(v, aVec(k), signedPerm))
      v = Mux(hit, cand, v)
    }
    v
  })
  val resultPerm2 = VecInit((0 until 16).map { i =>
    Mux(isGather, gatherResult(i), scatterResult(i))
  })

  val resultPerm = VecInit((0 until 16).map { i =>
    val r = i / 4
    val c = i % 4
    val cIdx = io.rs1(1, 0)
    val c64 = Cat(Fill(32, io.rs1(31)), io.rs1(31, 0)).asSInt
    val colShift = (c.U(64.W).asSInt + c64)
    val rowShift = (r.U(64.W).asSInt + c64)
    val colValid = colShift >= 0.S && colShift < 4.S
    val rowValid = rowShift >= 0.S && rowShift < 4.S
    val colBcast = bVec(Cat(r.U(2.W), cIdx))
    val rowBcast = bVec(Cat(cIdx, c.U(2.W)))
    val colShifted = Mux(colValid, bVec(Cat(r.U(2.W), colShift(1, 0))), 0.U)
    val rowShifted = Mux(rowValid, bVec(Cat(rowShift(1, 0), c.U(2.W))), 0.U)
    MuxCase(0.U(32.W), Seq(
      isColBcast -> colBcast,
      isRowBcast -> rowBcast,
      isColShift -> colShifted,
      isRowShift -> rowShifted
    ))
  })

  val resultReduce = VecInit((0 until 16).map { i =>
    val r = i / 4
    val c = i % 4
    val rowAddPrefix = (0 to c).map(k => aVec(r * 4 + k)).reduce(_ + _)
    val colAddPrefix = (0 to r).map(k => aVec(k * 4 + c)).reduce(_ + _)
    val rowMaxPrefix = (0 to c).map(k => aVec(r * 4 + k)).reduce((x, y) => max2Red(x, y))
    val colMaxPrefix = (0 to r).map(k => aVec(k * 4 + c)).reduce((x, y) => max2Red(x, y))
    val rowAdd = (0 until 4).map(k => aVec(r * 4 + k)).reduce(_ + _)
    val colAdd = (0 until 4).map(k => aVec(k * 4 + c)).reduce(_ + _)
    val rowMax = (0 until 4).map(k => aVec(r * 4 + k)).reduce((x, y) => max2Red(x, y))
    val colMax = (0 until 4).map(k => aVec(k * 4 + c)).reduce((x, y) => max2Red(x, y))
    val rowMin = (0 until 4).map(k => aVec(r * 4 + k)).reduce((x, y) => min2Red(x, y))
    val colMin = (0 until 4).map(k => aVec(k * 4 + c)).reduce((x, y) => min2Red(x, y))
    MuxCase(0.U(32.W), Seq(
      isPrefixAddCol -> colAddPrefix,
      isPrefixAddRow -> rowAddPrefix,
      isPrefixMaxCol -> colMaxPrefix,
      isPrefixMaxRow -> rowMaxPrefix,
      isReduceAddCol -> colAdd,
      isReduceAddRow -> rowAdd,
      isReduceMaxCol -> colMax,
      isReduceMaxRow -> rowMax,
      isReduceMinCol -> colMin,
      isReduceMinRow -> rowMin
    ))
  })

  val resultArith = VecInit((0 until 16).map { i =>
    val av = Mux(isArithX, scalar, aVec(i))
    val bv = bVec(i)
    val dv = oldDVec(i)
    val ae = ext32(av, signedArith)
    val be = ext32(bv, signedArith)
    val de = ext32(dv, signedArith)
    val prod = av * bv
    val prodBD = bv * dv
    val absA = Mux(signedArith && av(31), 0.U(64.W) - ae, ae)
    val absDiff = abs64(be - ae)
    val meanV = (ae + be).asSInt
    val hdiffV = (be - ae).asSInt
    val rmode = io.md0(28, 27)
    val maxCmp = Mux(signedArith, av.asSInt >= bv.asSInt, av >= bv)
    val minCmp = Mux(signedArith, av.asSInt <= bv.asSInt, av <= bv)
    val res = MuxCase(0.U(32.W), Seq(
      isAbs -> absA(31, 0),
      isAbsDiff -> absDiff(31, 0),
      isMean -> roundDiv2(meanV, rmode),
      isHdiff -> roundDiv2(hdiffV, rmode),
      isMax -> Mux(maxCmp, av, bv),
      isMin -> Mux(minCmp, av, bv),
      isMul -> prod(31, 0),
      isMulNeg -> (0.U(64.W) - prod)(31, 0),
      isMulAcc -> (de + prod)(31, 0),
      isMulAccNeg -> (de - prod)(31, 0),
      isMulAdd -> (ae + prodBD)(31, 0),
      isMulSub -> (ae - prodBD)(31, 0)
    ))
    res
  })

  // Debug moves have non-standard M-field placement:
  //   m.x: field[19:15] is the GPR data, field[24:20] is the GPR position.
  //   x.m: field[19:15] is the M source, field[24:20] is the GPR position.
  // The decoder presents the position value on source 0 for both, so only the
  // x.m M source needs a dedicated read address here.  The other read ports
  // are unused for moves and must not index the M file with the GPR fields.
  val isMmoveAny = isMmoveMX || isMmoveXM
  io.mReadAddr0 := Mux(isMmoveXM, ms1, Mux(isMmoveMX, 0.U, Mux(mSrc1M, ms1, ms2)))
  io.mReadAddr1 := Mux(isMmoveAny, 0.U, ms2)
  io.mReadAddr2 := Mux(isMmoveXM, 0.U, md)
  io.mdReadAddr0 := Mux(is2D, 0.U, md)
  io.mdReadAddr1 := ms1
  io.mdReadAddr2 := ms2
  io.accReadAddr := Mux(isMmovMA, ms1(p.accIdxWidth - 1, 0),
    Mux(is2D || isMmovAM || isMzeroAcc, accIdx(p.accIdxWidth - 1, 0), 0.U))
  io.mWriteAddr := Mux(isZip, ms1, md)
  val stateMData = MuxCase(0.U(p.mWidth.W), Seq(
    isMmovMA -> io.accData,
    isMmovMM -> io.mData0,
    isMrowid -> rowIdVec.asUInt,
    isMcolid -> colIdVec.asUInt,
    isMzeroM -> 0.U(p.mWidth.W)
  ))
  io.mWriteData := Mux(is2D, 0.U, Mux(isState, stateMData,
    Mux(isCompare, resultCmp.asUInt, Mux(isBitwise, resultBit.asUInt,
      Mux(isArith, resultArith.asUInt, Mux(isReduce, resultReduce.asUInt,
        Mux(isPerm, resultPerm.asUInt, Mux(isPerm2, resultPerm2.asUInt,
          Mux(isZip, zipResult0.asUInt, Mux(isMove, moveResultM,
            Mux(isFrint, resultFrint.asUInt, Mux(isScale, resultScale.asUInt,
              Mux(isScaleAcc, resultScaleAcc.asUInt, Mux(isPackUnpack, resultPack,
                result1D.asUInt))))))))))))))
  io.mWriteEn := io.owned && (
    (is1D && typesOk1D) || (isBitwise && typesOkBit) || (isCompare && typesOkCmp) ||
    (isState && mDestM && typesOkState) || (isArith && typesOkArith) ||
    (isReduce && typesOkReduce) || (isPerm && typesOkPerm) ||
    (isPerm2 && typesOkPerm2) || (isZip && typesOkZip) ||
    (isMmoveMX) || ((isMbcast || isMconv) && typesOkMove) || (isFrint && typesOkFrint) ||
    (isScale && typesOkScale) || (isScaleAcc && typesOkScaleAcc) ||
    (isPackUnpack && typesOkPack)
  ) && !indexInvalid
  io.mWriteEn1 := io.owned && isZip && typesOkZip && !indexInvalid
  io.mWriteAddr1 := ms2
  io.mWriteData1 := zipResult1.asUInt
  io.accAddr := accIdx(p.accIdxWidth - 1, 0)
  io.accWriteData := Mux(is2D, result2D.asUInt, Mux(isMmovAM, io.mData0, 0.U))
  io.accWen := io.owned && ((is2D && typesOk2D) || (isMmovAM && typesOkState) || (isMzeroAcc && typesOkState)) && !indexInvalid
  io.mUnSet := io.owned && implemented && !indexInvalid && !supportedTuple
  io.illegal := !decoder.io.legal ||
    (io.owned && decoder.io.legal && !implemented) ||
    (io.owned && implemented && indexInvalid)
  io.gprWen := io.owned && isMmoveXM && !indexInvalid
  io.gprAddr := io.instr(11, 7)
  io.gprData := moveResultGpr
}
