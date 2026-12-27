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

/** Single-issue view of ZttCore.
  *
  * The base core exposes raw, memory and sequential-math ports separately.
  * This wrapper accepts one instruction at a time on a conventional
  * valid/ready interface and returns one completion.  It is the intended
  * instruction-side boundary for a future XSAI functional-unit wrapper; the
  * memory request bus and CSR port are still exposed separately.
  */
class ZttIssue(val p: ZttParams = ZttParams()) extends Module {
  val io = IO(new Bundle {
    val msNonOff = Input(Bool())

    val issueValid = Input(Bool())
    val issueReady = Output(Bool())
    val issueInstr = Input(UInt(32.W))
    val issueRs1 = Input(UInt(64.W))
    val issueRs2 = Input(UInt(64.W))
    val issueDone = Output(Bool())
    val issueBusy = Output(Bool())
    val issueIllegal = Output(Bool())
    val issueUnSet = Output(Bool())
    val issueMisaligned = Output(Bool())
    val issueStore = Output(Bool())
    val issuePageFault = Output(Bool())
    val issueAccessFault = Output(Bool())
    val issueGuestPageFault = Output(Bool())

    val gprWen = Output(Bool())
    val gprAddr = Output(UInt(5.W))
    val gprData = Output(UInt(64.W))

    val csrAddr = Input(UInt(12.W))
    val csrRen = Input(Bool())
    val csrWen = Input(Bool())
    val csrWdata = Input(UInt(64.W))
    val csrRdata = Output(UInt(64.W))
    val csrIllegal = Output(Bool())

    val memReqValid = Output(Bool())
    val memReqReady = Input(Bool())
    val memReqWrite = Output(Bool())
    val memReqAddr = Output(UInt(64.W))
    val memReqWdata = Output(UInt(32.W))
    val memRdata = Input(UInt(32.W))
    val memPageFault = Input(Bool())
    val memAccessFault = Input(Bool())
    val memGuestPageFault = Input(Bool())

    val owned = Output(Bool())
    val un = Output(Bool())
    val msInit = Output(Bool())

    val dbgMWe = Input(Bool())
    val dbgMAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMData = Input(UInt(p.mWidth.W))
    val dbgMReadAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMReadData = Output(UInt(p.mWidth.W))
    val dbgMdReadAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMdReadData = Output(UInt(32.W))
  })

  private val idle :: execState :: memState :: mathState :: doneState :: Nil = Enum(5)
  val state = RegInit(idle)
  val instrReg = RegInit(0.U(32.W))
  val rs1Reg = RegInit(0.U(64.W))
  val rs2Reg = RegInit(0.U(64.W))
  val illegalReg = RegInit(false.B)
  val unSetReg = RegInit(false.B)
  val misalignedReg = RegInit(false.B)
  val storeReg = RegInit(false.B)
  val pageFaultReg = RegInit(false.B)
  val accessFaultReg = RegInit(false.B)
  val guestPageFaultReg = RegInit(false.B)
  val gprWenReg = RegInit(false.B)
  val gprAddrReg = RegInit(0.U(5.W))
  val gprDataReg = RegInit(0.U(64.W))

  val decoder = Module(new ZttDecoder)
  decoder.io.instr := io.issueInstr

  val isMem = decoder.io.op === ZttOp.mls1r || decoder.io.op === ZttOp.mlsRm ||
    decoder.io.op === ZttOp.mlsCm || decoder.io.op === ZttOp.mlsSt ||
    decoder.io.op === ZttOp.mlsTst || decoder.io.op === ZttOp.mss1r ||
    decoder.io.op === ZttOp.mssRm || decoder.io.op === ZttOp.mssCm ||
    decoder.io.op === ZttOp.mssSt || decoder.io.op === ZttOp.mssTst
  val isMath = decoder.io.op === ZttOp.mrecEw || decoder.io.op === ZttOp.msqrtEw ||
    decoder.io.op === ZttOp.mrsqrtEw || decoder.io.op === ZttOp.mexp2Ew ||
    decoder.io.op === ZttOp.mlog2Ew || decoder.io.op === ZttOp.msinEw ||
    decoder.io.op === ZttOp.mcosEw || decoder.io.op === ZttOp.mtanhEw ||
    decoder.io.op === ZttOp.mlog2subEw || decoder.io.op === ZttOp.mlog2subEwX ||
    decoder.io.op === ZttOp.msublog2Ew || decoder.io.op === ZttOp.msublog2EwX
  val accept = state === idle && io.issueValid
  val acceptMem = accept && isMem
  val acceptMath = accept && isMath

  val core = Module(new ZttCore(p))
  core.io.msNonOff := io.msNonOff
  core.io.cmd := 0.U
  core.io.idx := 0.U
  core.io.xdata := 0.U
  core.io.rawValid := state === execState
  core.io.rawInstr := instrReg
  core.io.rawRs1 := rs1Reg
  core.io.rawRs2 := rs2Reg
  core.io.memStart := acceptMem
  core.io.memInstr := Mux(state === idle, io.issueInstr, instrReg)
  core.io.memRs1 := Mux(state === idle, io.issueRs1, rs1Reg)
  core.io.memRs2 := Mux(state === idle, io.issueRs2, rs2Reg)
  core.io.mathStart := acceptMath
  core.io.mathInstr := Mux(state === idle, io.issueInstr, instrReg)
  core.io.mathRs1 := Mux(state === idle, io.issueRs1, rs1Reg)
  core.io.csrAddr := io.csrAddr
  core.io.csrRen := io.csrRen
  core.io.csrWen := io.csrWen
  core.io.csrWdata := io.csrWdata
  core.io.memReqReady := io.memReqReady
  core.io.memRdata := io.memRdata
  core.io.memPageFault := io.memPageFault
  core.io.memAccessFault := io.memAccessFault
  core.io.memGuestPageFault := io.memGuestPageFault
  core.io.dbgMWe := io.dbgMWe
  core.io.dbgMAddr := io.dbgMAddr
  core.io.dbgMData := io.dbgMData
  core.io.dbgMReadAddr := io.dbgMReadAddr
  core.io.dbgMdReadAddr := io.dbgMdReadAddr
  core.io.dbgAccWe := false.B
  core.io.dbgAccAddr := 0.U
  core.io.dbgAccData := 0.U
  core.io.dbgAccReadAddr := 0.U
  core.io.dbgAdReadAddr := 0.U

  when(accept) {
    instrReg := io.issueInstr
    rs1Reg := io.issueRs1
    rs2Reg := io.issueRs2
    state := Mux(isMem, memState, Mux(isMath, mathState, execState))
    illegalReg := false.B
    unSetReg := false.B
    misalignedReg := false.B
    storeReg := false.B
    pageFaultReg := false.B
    accessFaultReg := false.B
    guestPageFaultReg := false.B
    gprWenReg := false.B
  }

  when(state === execState) {
    illegalReg := core.io.rawIllegal
    unSetReg := core.io.rawUnSet
    gprWenReg := core.io.gprWen
    gprAddrReg := core.io.gprAddr
    gprDataReg := core.io.gprData
    state := doneState
  }

  when(state === memState && core.io.memDone) {
    illegalReg := core.io.memIllegal
    unSetReg := core.io.memUnSet
    misalignedReg := core.io.memMisaligned
    storeReg := core.io.memReqWrite
    pageFaultReg := core.io.memPageFaultOut
    accessFaultReg := core.io.memAccessFaultOut
    guestPageFaultReg := core.io.memGuestPageFaultOut
    gprWenReg := false.B
    state := doneState
  }

  when(state === mathState && core.io.mathDone) {
    illegalReg := core.io.mathIllegal
    unSetReg := core.io.mathUnSet
    gprWenReg := false.B
    state := doneState
  }

  when(state === doneState) {
    state := idle
  }

  io.issueReady := state === idle
  io.issueDone := state === doneState
  io.issueBusy := state =/= idle
  io.issueIllegal := state === doneState && illegalReg
  io.issueUnSet := state === doneState && unSetReg
  io.issueMisaligned := state === doneState && misalignedReg
  io.issueStore := storeReg
  io.issuePageFault := state === doneState && pageFaultReg
  io.issueAccessFault := state === doneState && accessFaultReg
  io.issueGuestPageFault := state === doneState && guestPageFaultReg
  io.gprWen := state === doneState && gprWenReg
  io.gprAddr := gprAddrReg
  io.gprData := gprDataReg
  io.csrRdata := core.io.csrRdata
  io.csrIllegal := core.io.illegal
  io.memReqValid := core.io.memReqValid
  io.memReqWrite := core.io.memReqWrite
  io.memReqAddr := core.io.memReqAddr
  io.memReqWdata := core.io.memReqWdata
  io.owned := core.io.owned
  io.un := core.io.un
  io.msInit := core.io.msInit
  io.dbgMReadData := core.io.dbgMReadData
  io.dbgMdReadData := core.io.dbgMdReadData
}
