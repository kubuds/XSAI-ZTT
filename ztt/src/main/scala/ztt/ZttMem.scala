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

/** Intentional first memory slice for the Ztt prototype.
  *
  * The interface is a single-beat, zero-latency request port for the 32-bit
  * baseline: one element is transferred whenever reqValid and reqReady meet.
  * The optional engine adapter adds translation and page/access-fault
  * handling; PMP/protection, multi-cycle response handling and ordering are
  * still to be added before this is connected to XiangShan.
  *
  * Supported shapes are the ten v0.6 load/store encodings for N=4 and
  * non-packed int32: 1r, row-major, column-major, strided rows and transposed
  * strided.  The address layout follows the common memory contract.
  */
class ZttMem(val p: ZttParams = ZttParams()) extends Module {
  val io = IO(new Bundle {
    val start = Input(Bool())
    val instr = Input(UInt(32.W))
    val rs1 = Input(UInt(64.W))
    val rs2 = Input(UInt(64.W))
    val mData = Input(UInt(p.mWidth.W))
    val mdType = Input(UInt(32.W))
    val owned = Input(Bool())

    val mWriteEn = Output(Bool())
    val mWriteAddr = Output(UInt(p.mIdxWidth.W))
    val mWriteData = Output(UInt(p.mWidth.W))

    val memReqValid = Output(Bool())
    val memReqReady = Input(Bool())
    val memReqWrite = Output(Bool())
    val memReqAddr = Output(UInt(64.W))
    val memReqWdata = Output(UInt(32.W))
    val memRdata = Input(UInt(32.W))
    val memPageFault = Input(Bool())
    val memAccessFault = Input(Bool())
    val memGuestPageFault = Input(Bool())

    val busy = Output(Bool())
    val done = Output(Bool())
    val illegal = Output(Bool())
    val unSet = Output(Bool())
    val misaligned = Output(Bool())
    val pageFault = Output(Bool())
    val accessFault = Output(Bool())
    val guestPageFault = Output(Bool())
  })

  private val idle :: run :: doneState :: Nil = Enum(3)
  val state = RegInit(idle)
  val elem = RegInit(0.U(4.W))
  val buf = RegInit(VecInit(Seq.fill(16)(0.U(32.W))))
  val baseReg = RegInit(0.U(64.W))
  val strideReg = RegInit(0.U(64.W))
  val mDataReg = RegInit(0.U(p.mWidth.W))
  val mIdxReg = RegInit(0.U(p.mIdxWidth.W))
  val isWriteReg = RegInit(false.B)
  val isCmReg = RegInit(false.B)
  val isStReg = RegInit(false.B)
  val isTstReg = RegInit(false.B)
  val errorKind = RegInit(0.U(3.W))

  val decoder = Module(new ZttDecoder)
  decoder.io.instr := io.instr

  val is1rNow = decoder.io.op === ZttOp.mls1r || decoder.io.op === ZttOp.mss1r
  val isRmNow = decoder.io.op === ZttOp.mlsRm || decoder.io.op === ZttOp.mssRm
  val isCmNow = decoder.io.op === ZttOp.mlsCm || decoder.io.op === ZttOp.mssCm
  val isStNow = decoder.io.op === ZttOp.mlsSt || decoder.io.op === ZttOp.mssSt
  val isTstNow = decoder.io.op === ZttOp.mlsTst || decoder.io.op === ZttOp.mssTst
  val isStoreNow = decoder.io.op === ZttOp.mss1r || decoder.io.op === ZttOp.mssRm ||
    decoder.io.op === ZttOp.mssCm || decoder.io.op === ZttOp.mssSt ||
    decoder.io.op === ZttOp.mssTst
  val isMemoryNow = is1rNow || isRmNow || isCmNow || isStNow || isTstNow
  val mIdxNow = decoder.io.instr(11, 7)

  val badOp = !decoder.io.legal || !isMemoryNow
  val badIdx = mIdxNow >= p.numM.U
  val badType = !is1rNow && !ZttType.isInt32(io.mdType)
  val badAlign = io.rs1(1, 0) =/= 0.U
  val illegalNow = badOp || badIdx || !io.owned
  val unSetNow = !illegalNow && badType
  val misNow = !illegalNow && !unSetNow && badAlign
  val errorNow = illegalNow || unSetNow || misNow

  val row = elem / p.n.U
  val col = elem % p.n.U
  val elemOffset = elem * 4.U
  val cmOffset = (col * p.n.U + row) * 4.U
  val stOffset = row * strideReg + col * 4.U
  val tstOffset = col * strideReg + row * 4.U
  val offset = MuxCase(elemOffset, Seq(
    isCmReg -> cmOffset,
    isStReg -> stOffset,
    isTstReg -> tstOffset
  ))
  val mDataVec = mDataReg.asTypeOf(Vec(16, UInt(32.W)))

  when(io.start && state === idle) {
    state := Mux(errorNow, doneState, run)
    elem := 0.U
    buf := VecInit(Seq.fill(16)(0.U(32.W)))
    baseReg := io.rs1
    strideReg := io.rs2
    mDataReg := io.mData
    mIdxReg := mIdxNow(p.mIdxWidth - 1, 0)
    isWriteReg := isStoreNow
    isCmReg := isCmNow
    isStReg := isStNow
    isTstReg := isTstNow
    errorKind := Mux(illegalNow, 1.U, Mux(unSetNow, 2.U, Mux(misNow, 3.U, 0.U)))
  }

  when(state === run && io.memReqReady) {
    when(io.memAccessFault) {
      errorKind := 5.U
      state := doneState
    }.elsewhen(io.memGuestPageFault) {
      errorKind := 6.U
      state := doneState
    }.elsewhen(io.memPageFault) {
      errorKind := 4.U
      state := doneState
    }.otherwise {
      when(!isWriteReg) {
        buf(elem) := io.memRdata
      }
      when(elem === 15.U) {
        state := doneState
      }.otherwise {
        elem := elem + 1.U
      }
    }
  }

  when(state === doneState) {
    state := idle
    elem := 0.U
  }

  io.memReqValid := state === run
  io.memReqWrite := isWriteReg
  io.memReqAddr := (baseReg + offset)(63, 0)
  io.memReqWdata := mDataVec(elem)

  io.mWriteEn := state === doneState && errorKind === 0.U && !isWriteReg
  io.mWriteAddr := mIdxReg
  io.mWriteData := buf.asUInt
  io.busy := state =/= idle
  io.done := state === doneState
  io.illegal := state === doneState && errorKind === 1.U
  io.unSet := state === doneState && errorKind === 2.U
  io.misaligned := state === doneState && errorKind === 3.U
  io.pageFault := state === doneState && errorKind === 4.U
  io.accessFault := state === doneState && errorKind === 5.U
  io.guestPageFault := state === doneState && errorKind === 6.U
}
