package xiangshan.backend.fu.wrapper

import org.chipsalliance.cde.config.Parameters
import chisel3._
import chisel3.util._
import xiangshan._
import xiangshan.ExceptionNO.{illegalInstr, loadAddrMisaligned, storeAddrMisaligned}
import xiangshan.backend.fu.{FuConfig, FuncUnit}
import ztt.{ZttIssue, ZttParams}

/** XSAI functional-unit wrapper around the Ztt single-issue engine.
  *
  * The raw 32-bit instruction is carried in the 64-bit immediate field for
  * now.  Decode support and the memory/CSR connections are follow-up work; the
  * wrapper exists so the Ztt engine can be compiled as an XSAI FU.
  */
class ZttFU(cfg: FuConfig)(implicit p: Parameters) extends FuncUnit(cfg) {
  connectNonPipedCtrlSingal

  val issue = Module(new ZttIssue(ZttParams()))
  issue.io.msNonOff := true.B
  issue.io.csrAddr := 0.U
  issue.io.csrRen := false.B
  issue.io.csrWen := false.B
  issue.io.csrWdata := 0.U
  if (cfg.zttExternalMemPort) {
    issue.io.memReqReady := io.zttMem.get.reqReady
    issue.io.memRdata := io.zttMem.get.rdata
    io.zttMem.get.reqValid := issue.io.memReqValid
    io.zttMem.get.reqWrite := issue.io.memReqWrite
    io.zttMem.get.reqAddr := issue.io.memReqAddr
    io.zttMem.get.reqWdata := issue.io.memReqWdata
  } else if (cfg.zttLocalMem) {
    val localMem = Module(new ZttLocalMem)
    localMem.io.reqValid := issue.io.memReqValid
    localMem.io.reqWrite := issue.io.memReqWrite
    localMem.io.reqAddr := issue.io.memReqAddr
    localMem.io.reqWdata := issue.io.memReqWdata
    issue.io.memReqReady := localMem.io.reqReady
    issue.io.memRdata := localMem.io.rdata
  } else {
    issue.io.memReqReady := false.B
    issue.io.memRdata := 0.U
  }
  issue.io.dbgMWe := false.B
  issue.io.dbgMAddr := 0.U
  issue.io.dbgMData := 0.U
  issue.io.dbgMReadAddr := 0.U
  issue.io.dbgMdReadAddr := 0.U

  val doneReg = RegInit(false.B)
  val dataReg = RegInit(0.U(64.W))
  val wenReg = RegInit(false.B)
  val illegalReg = RegInit(false.B)
  val misalignedReg = RegInit(false.B)
  val storeReg = RegInit(false.B)

  io.in.ready := issue.io.issueReady && !doneReg
  issue.io.issueValid := io.in.fire
  issue.io.issueInstr := io.in.bits.data.imm(31, 0)
  issue.io.issueRs1 := io.in.bits.data.src(0)
  issue.io.issueRs2 := io.in.bits.data.src(1)

  when(issue.io.issueDone) {
    doneReg := true.B
    dataReg := issue.io.gprData
    wenReg := issue.io.gprWen
    illegalReg := issue.io.issueIllegal
    misalignedReg := issue.io.issueMisaligned
    storeReg := issue.io.issueStore
  }
  when(doneReg && io.out.ready) {
    doneReg := false.B
  }

  io.out.valid := doneReg
  io.out.bits.res.data := dataReg
  io.out.bits.ctrl.rfWen.get := wenReg
  io.out.bits.ctrl.exceptionVec.get := 0.U.asTypeOf(io.out.bits.ctrl.exceptionVec.get)
  io.out.bits.ctrl.exceptionVec.get(illegalInstr) := illegalReg
  when(misalignedReg) {
    when(storeReg) {
      io.out.bits.ctrl.exceptionVec.get(storeAddrMisaligned) := true.B
    }.otherwise {
      io.out.bits.ctrl.exceptionVec.get(loadAddrMisaligned) := true.B
    }
  }
}
