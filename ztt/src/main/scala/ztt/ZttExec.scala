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

/** First execution slice for Ztt v0.6: 32-bit elementwise add/subtract.
  *
  * Supported instructions:
  *   madd.ew, madd.ew.x, msub.ew, msub.ew.x
  * Supported datatypes: signed/unsigned 32-bit integer.  FP32 tuples and every
  * other datatype are reported as unsupported (UN) without a destination write.
  */
class ZttExec(val p: ZttParams = ZttParams()) extends Module {
  val io = IO(new Bundle {
    val instr = Input(UInt(32.W))
    val rs1 = Input(UInt(64.W))
    val rs2 = Input(UInt(64.W))
    val owned = Input(Bool())
    val mData0 = Input(UInt(p.mWidth.W))
    val mData1 = Input(UInt(p.mWidth.W))
    val md0 = Input(UInt(32.W))
    val md1 = Input(UInt(32.W))
    val md2 = Input(UInt(32.W))
    val amestype = Input(UInt(32.W))

    val mReadAddr0 = Output(UInt(p.mIdxWidth.W))
    val mReadAddr1 = Output(UInt(p.mIdxWidth.W))
    val mdReadAddr0 = Output(UInt(p.mIdxWidth.W))
    val mdReadAddr1 = Output(UInt(p.mIdxWidth.W))
    val mdReadAddr2 = Output(UInt(p.mIdxWidth.W))
    val mWriteEn = Output(Bool())
    val mWriteAddr = Output(UInt(p.mIdxWidth.W))
    val mWriteData = Output(UInt(p.mWidth.W))
    val mUnSet = Output(Bool())
    val illegal = Output(Bool())
    val gprWen = Output(Bool())
    val gprData = Output(UInt(64.W))
  })

  val decoder = Module(new ZttDecoder)
  decoder.io.instr := io.instr

  val md = io.instr(11, 7)
  val ms1 = io.instr(19, 15)
  val ms2 = io.instr(24, 20)

  val isMadd = decoder.io.op === ZttOp.maddEw
  val isMaddX = decoder.io.op === ZttOp.maddEwX
  val isMsub = decoder.io.op === ZttOp.msubEw
  val isMsubX = decoder.io.op === ZttOp.msubEwX
  val isScalar = isMaddX || isMsubX
  val isSub = isMsub || isMsubX
  val implemented = isMadd || isMaddX || isMsub || isMsubX

  val destOk = ZttType.isInt32(io.md0)
  val srcTypeOk = Mux(
    isScalar,
    ZttType.isInt32(io.md2) && ZttType.isInt32(io.amestype),
    ZttType.isInt32(io.md1) && ZttType.isInt32(io.md2)
  )
  val typesOk = destOk && srcTypeOk

  val aVec = io.mData0.asTypeOf(Vec(16, UInt(32.W)))
  val bVec = io.mData1.asTypeOf(Vec(16, UInt(32.W)))
  val scalar = io.rs1(31, 0)
  val result = VecInit((0 until 16).map { i =>
    val a = Mux(isScalar, scalar, aVec(i))
    val r = Mux(isSub, bVec(i) - a, a + bVec(i))
    r(31, 0)
  })

  val supportedTuple = implemented && typesOk
  io.mReadAddr0 := Mux(isScalar, ms2, ms1)
  io.mReadAddr1 := ms2
  io.mdReadAddr0 := md
  io.mdReadAddr1 := ms1
  io.mdReadAddr2 := ms2
  io.mWriteAddr := md
  io.mWriteData := result.asUInt
  io.mWriteEn := io.owned && supportedTuple
  io.mUnSet := io.owned && implemented && !typesOk
  io.illegal := !decoder.io.legal || (io.owned && decoder.io.legal && !implemented)
  io.gprWen := false.B
  io.gprData := 0.U
}
