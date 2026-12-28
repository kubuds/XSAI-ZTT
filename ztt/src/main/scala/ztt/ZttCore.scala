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

/** Small integration wrapper for the state block and the current integer
  * execution slice.  The raw-instruction port is independent of the command
  * port; a user must not drive both in the same cycle.
  */
class ZttCore(val p: ZttParams = ZttParams()) extends Module {
  val io = IO(new Bundle {
    val msNonOff = Input(Bool())

    // Architectural command path (resource/datatype/state operations).
    val cmd = Input(UInt(4.W))
    val idx = Input(UInt(5.W))
    val xdata = Input(UInt(64.W))

    // Raw Ztt instruction path.
    val rawValid = Input(Bool())
    val rawInstr = Input(UInt(32.W))
    val rawRs1 = Input(UInt(64.W))
    val rawRs2 = Input(UInt(64.W))
    val rawIllegal = Output(Bool())
    val rawUnSet = Output(Bool())
    val gprWen = Output(Bool())
    val gprAddr = Output(UInt(5.W))
    val gprData = Output(UInt(64.W))

    // Memory command path.  It is independent of rawValid; a user must not
    // issue both in the same cycle.
    val memStart = Input(Bool())
    val memInstr = Input(UInt(32.W))
    val memRs1 = Input(UInt(64.W))
    val memRs2 = Input(UInt(64.W))
    val memDone = Output(Bool())
    val memBusy = Output(Bool())
    val memIllegal = Output(Bool())
    val memUnSet = Output(Bool())
    val memMisaligned = Output(Bool())
    val memPageFaultOut = Output(Bool())
    val memAccessFaultOut = Output(Bool())
    val memGuestPageFaultOut = Output(Bool())
    val memReqValid = Output(Bool())
    val memReqReady = Input(Bool())
    val memReqWrite = Output(Bool())
    val memReqAddr = Output(UInt(64.W))
    val memReqWdata = Output(UInt(32.W))
    val memRdata = Input(UInt(32.W))
    val memPageFault = Input(Bool())
    val memAccessFault = Input(Bool())
    val memGuestPageFault = Input(Bool())

    // Math command path for the sequential mrec/msqrt/mrsqrt unit.
    val mathStart = Input(Bool())
    val mathInstr = Input(UInt(32.W))
    val mathRs1 = Input(UInt(64.W))
    val mathDone = Output(Bool())
    val mathBusy = Output(Bool())
    val mathIllegal = Output(Bool())
    val mathUnSet = Output(Bool())

    val csrAddr = Input(UInt(12.W))
    val csrRen = Input(Bool())
    val csrWen = Input(Bool())
    val csrWdata = Input(UInt(64.W))
    val csrRdata = Output(UInt(64.W))

    val rdata = Output(UInt(64.W))
    val illegal = Output(Bool())
    val msInit = Output(Bool())
    val owned = Output(Bool())
    val un = Output(Bool())

    val dbgMWe = Input(Bool())
    val dbgMAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMData = Input(UInt(p.mWidth.W))
    val dbgMReadAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMReadData = Output(UInt(p.mWidth.W))
    val dbgAccWe = Input(Bool())
    val dbgAccAddr = Input(UInt(p.accIdxWidth.W))
    val dbgAccData = Input(UInt(p.accWidth.W))
    val dbgAccReadAddr = Input(UInt(p.accIdxWidth.W))
    val dbgAccReadData = Output(UInt(p.accWidth.W))
    val dbgMdReadAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMdReadData = Output(UInt(32.W))
    val dbgAdReadAddr = Input(UInt(p.accIdxWidth.W))
    val dbgAdReadData = Output(UInt(32.W))
  })

  val state = Module(new ZttState(p))
  val exec = Module(new ZttExec(p))
  val mem = Module(new ZttMem(p))
  val math = Module(new ZttMath(p))

  val isMgmt = io.rawValid && io.rawInstr(6, 0) === "h2b".U &&
    (exec.io.op === ZttOp.ameAcquire || exec.io.op === ZttOp.ameRelease ||
    exec.io.op === ZttOp.agettyp || exec.io.op === ZttOp.asettyp ||
      exec.io.op === ZttOp.mgettyp || exec.io.op === ZttOp.msettyp)
  val mgmtCmd = Mux(exec.io.op === ZttOp.ameAcquire, ZttState.cmdAcquire,
    Mux(exec.io.op === ZttOp.ameRelease, ZttState.cmdRelease,
      Mux(exec.io.op === ZttOp.agettyp, ZttState.cmdAgettyp,
        Mux(exec.io.op === ZttOp.asettyp, ZttState.cmdAsettyp,
          Mux(exec.io.op === ZttOp.mgettyp, ZttState.cmdMgettyp, ZttState.cmdMsettyp)))))
  val mgmtIdx = Mux(exec.io.op === ZttOp.agettyp || exec.io.op === ZttOp.mgettyp,
    io.rawInstr(19, 15), io.rawInstr(11, 7))
  val mgmtXdata = Mux(exec.io.op === ZttOp.ameAcquire || exec.io.op === ZttOp.asettyp ||
    exec.io.op === ZttOp.msettyp, io.rawRs1, 0.U)
  val mgmtGprWen = exec.io.op === ZttOp.ameAcquire || exec.io.op === ZttOp.agettyp ||
    exec.io.op === ZttOp.mgettyp

  // Standard CSR instructions targeting the Ztt CSR window.  They are carried
  // on the raw path so the Ztt FU owns their read-modify-write semantics.
  val isCsrOp = io.rawInstr(6, 0) === "h73".U &&
    io.rawInstr(14, 12) =/= 0.U && io.rawInstr(14, 12) =/= 4.U
  val isZttCsrAddr = io.rawInstr(31, 20) === "h800".U ||
    (io.rawInstr(31, 20) >= "hcc0".U && io.rawInstr(31, 20) <= "hcc5".U)
  val isCsr = io.rawValid && isCsrOp && isZttCsrAddr
  val csrOp = io.rawInstr(13, 12)
  val csrSrc = Mux(io.rawInstr(14), io.rawInstr(19, 15).pad(64), io.rawRs1)
  // CSRRS/CSRRC (and their immediate forms) are writes when their rs1/zimm
  // field is non-zero, even if the source register value is zero.  CSRRW and
  // CSRRWI always write.
  val csrWrite = Mux(csrOp === 1.U, true.B,
    Mux(csrOp === 2.U || csrOp === 3.U, io.rawInstr(19, 15) =/= 0.U, false.B))
  val csrWdata = Mux(csrOp === 1.U, csrSrc,
    Mux(csrOp === 2.U, state.io.csrRdata | csrSrc, state.io.csrRdata & ~csrSrc))

  // Command/CSR path.
  state.io.msNonOff := io.msNonOff
  state.io.cmd := Mux(isMgmt, mgmtCmd, io.cmd)
  state.io.idx := Mux(isMgmt, mgmtIdx, io.idx)
  state.io.xdata := Mux(isMgmt, mgmtXdata, io.xdata)
  state.io.csrAddr := Mux(isCsr, io.rawInstr(31, 20), io.csrAddr)
  state.io.csrRen := Mux(isCsr, true.B, io.csrRen)
  state.io.csrWen := Mux(isCsr, csrWrite, io.csrWen)
  state.io.csrWdata := Mux(isCsr, csrWdata, io.csrWdata)
  state.io.dbgMWe := io.dbgMWe
  state.io.dbgMAddr := io.dbgMAddr
  state.io.dbgMData := io.dbgMData
  state.io.dbgMReadAddr := io.dbgMReadAddr
  state.io.dbgAccWe := io.dbgAccWe
  state.io.dbgAccAddr := io.dbgAccAddr
  state.io.dbgAccData := io.dbgAccData
  state.io.dbgAccReadAddr := io.dbgAccReadAddr
  state.io.dbgMdReadAddr := io.dbgMdReadAddr
  state.io.dbgAdReadAddr := io.dbgAdReadAddr

  // Raw instruction path.
  exec.io.instr := io.rawInstr
  exec.io.rs1 := io.rawRs1
  exec.io.rs2 := io.rawRs2
  exec.io.owned := state.io.owned
  exec.io.amestype := state.io.amestype
  exec.io.accData := state.io.accReadData
  exec.io.adType := state.io.adReadData

  state.io.mReadAddr0 := exec.io.mReadAddr0
  state.io.mReadAddr1 := exec.io.mReadAddr1
  state.io.mReadAddr2 := exec.io.mReadAddr2
  state.io.accReadAddr := exec.io.accReadAddr
  state.io.mdReadAddr0 := exec.io.mdReadAddr0
  state.io.mdReadAddr1 := exec.io.mdReadAddr1
  state.io.mdReadAddr2 := exec.io.mdReadAddr2
  exec.io.mData0 := state.io.mReadData0
  exec.io.mData1 := state.io.mReadData1
  exec.io.mData2 := state.io.mReadData2
  exec.io.md0 := state.io.mdReadData0
  exec.io.md1 := state.io.mdReadData1
  exec.io.md2 := state.io.mdReadData2

  mem.io.owned := state.io.owned
  mem.io.start := io.memStart
  mem.io.instr := io.memInstr
  mem.io.rs1 := io.memRs1
  mem.io.rs2 := io.memRs2
  state.io.mReadAddr3 := io.memInstr(11, 7)(p.mIdxWidth - 1, 0)
  state.io.mdReadAddr3 := io.memInstr(11, 7)(p.mIdxWidth - 1, 0)
  mem.io.mData := state.io.mReadData3
  mem.io.mdType := state.io.mdReadData3

  math.io.owned := state.io.owned
  math.io.start := io.mathStart
  math.io.instr := io.mathInstr
  math.io.mData := state.io.mReadData4
  math.io.mDataB := state.io.mReadData5
  math.io.srcType := state.io.mdReadData4
  math.io.bType := state.io.mdReadData6
  math.io.scalar := io.mathRs1
  math.io.scalarType := state.io.amestype
  math.io.dstType := state.io.mdReadData5
  state.io.mReadAddr4 := io.mathInstr(19, 15)(p.mIdxWidth - 1, 0)
  state.io.mdReadAddr4 := io.mathInstr(19, 15)(p.mIdxWidth - 1, 0)
  state.io.mdReadAddr5 := io.mathInstr(11, 7)(p.mIdxWidth - 1, 0)
  state.io.mReadAddr5 := io.mathInstr(24, 20)(p.mIdxWidth - 1, 0)
  state.io.mdReadAddr6 := io.mathInstr(24, 20)(p.mIdxWidth - 1, 0)

  state.io.mWriteEn := math.io.mWriteEn || mem.io.mWriteEn || (io.rawValid && exec.io.mWriteEn)
  state.io.mWriteAddr := Mux(math.io.mWriteEn, math.io.mWriteAddr,
    Mux(mem.io.mWriteEn, mem.io.mWriteAddr, exec.io.mWriteAddr))
  state.io.mWriteData := Mux(math.io.mWriteEn, math.io.mWriteData,
    Mux(mem.io.mWriteEn, mem.io.mWriteData, exec.io.mWriteData))
  state.io.mWriteEn1 := io.rawValid && exec.io.mWriteEn1
  state.io.mWriteAddr1 := exec.io.mWriteAddr1
  state.io.mWriteData1 := exec.io.mWriteData1
  state.io.accWriteEn := io.rawValid && exec.io.accWen
  state.io.accWriteAddr := exec.io.accAddr
  state.io.accWriteData := exec.io.accWriteData
  state.io.unSet := (io.rawValid && exec.io.mUnSet) || mem.io.unSet || math.io.unSet

  io.rawIllegal := io.rawValid && Mux(isMgmt || isCsr, state.io.illegal, exec.io.illegal || !state.io.owned)
  io.rawUnSet := io.rawValid && state.io.un
  io.gprWen := io.rawValid && Mux(isMgmt, mgmtGprWen,
    Mux(isCsr, io.rawInstr(11, 7) =/= 0.U, exec.io.gprWen))
  io.gprAddr := Mux(isMgmt, io.rawInstr(11, 7),
    Mux(isCsr, io.rawInstr(11, 7), exec.io.gprAddr))
  io.gprData := Mux(isMgmt, state.io.rdata,
    Mux(isCsr, state.io.csrRdata, exec.io.gprData))
  io.csrRdata := state.io.csrRdata
  io.rdata := state.io.rdata
  io.illegal := state.io.illegal
  io.msInit := state.io.msInit
  io.owned := state.io.owned
  io.un := state.io.un
  io.dbgMReadData := state.io.dbgMReadData
  io.dbgAccReadData := state.io.dbgAccReadData
  io.dbgMdReadData := state.io.dbgMdReadData
  io.dbgAdReadData := state.io.dbgAdReadData

  io.memDone := mem.io.done
  io.memBusy := mem.io.busy
  io.memIllegal := mem.io.illegal
  io.memUnSet := mem.io.unSet
  io.memMisaligned := mem.io.misaligned
  io.memPageFaultOut := mem.io.pageFault
  io.memAccessFaultOut := mem.io.accessFault
  io.memGuestPageFaultOut := mem.io.guestPageFault
  io.memReqValid := mem.io.memReqValid
  io.memReqWrite := mem.io.memReqWrite
  io.memReqAddr := mem.io.memReqAddr
  io.memReqWdata := mem.io.memReqWdata
  mem.io.memReqReady := io.memReqReady
  mem.io.memRdata := io.memRdata
  mem.io.memPageFault := io.memPageFault
  mem.io.memAccessFault := io.memAccessFault
  mem.io.memGuestPageFault := io.memGuestPageFault
  io.mathDone := math.io.done
  io.mathBusy := math.io.busy
  io.mathIllegal := math.io.illegal
  io.mathUnSet := math.io.unSet
}
