// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttCoreMgmtTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttCore raw management"

  private def idle(dut: ZttCore): Unit = {
    dut.io.msNonOff.poke(true.B)
    dut.io.cmd.poke(0.U)
    dut.io.idx.poke(0.U)
    dut.io.xdata.poke(0.U)
    dut.io.rawValid.poke(false.B)
    dut.io.rawInstr.poke(0.U)
    dut.io.rawRs1.poke(0.U)
    dut.io.rawRs2.poke(0.U)
    dut.io.memStart.poke(false.B)
    dut.io.memInstr.poke(0.U)
    dut.io.memRs1.poke(0.U)
    dut.io.memRs2.poke(0.U)
    dut.io.memReqReady.poke(false.B)
    dut.io.memRdata.poke(0.U)
    dut.io.mathStart.poke(false.B)
    dut.io.mathInstr.poke(0.U)
    dut.io.mathRs1.poke(0.U)
    dut.io.csrAddr.poke(0.U)
    dut.io.csrRen.poke(false.B)
    dut.io.csrWen.poke(false.B)
    dut.io.csrWdata.poke(0.U)
    dut.io.dbgMWe.poke(false.B)
    dut.io.dbgMAddr.poke(0.U)
    dut.io.dbgMData.poke(0.U)
    dut.io.dbgMReadAddr.poke(0.U)
    dut.io.dbgAccWe.poke(false.B)
    dut.io.dbgAccAddr.poke(0.U)
    dut.io.dbgAccData.poke(0.U)
    dut.io.dbgAccReadAddr.poke(0.U)
    dut.io.dbgMdReadAddr.poke(0.U)
    dut.io.dbgAdReadAddr.poke(0.U)
    dut.clock.step()
  }

  private def raw(dut: ZttCore, name: String, rd: Int, rs1: Int): Unit = {
    dut.io.rawValid.poke(true.B)
    dut.io.rawInstr.poke((ZttDecode.byName(name).value | (BigInt(rd) << 7) | (BigInt(rs1) << 15)).U)
  }

  "raw ame.acquire/release/msettyp/mgettyp" should "update ownership and datatypes" in {
    test(new ZttCore) { dut =>
      idle(dut)
      raw(dut, "ame.acquire", rd = 1, rs1 = 0)
      dut.io.rawRs1.poke(0.U)
      dut.io.rawIllegal.expect(false.B)
      dut.io.gprWen.expect(true.B)
      dut.io.gprAddr.expect(1.U)
      dut.io.gprData.expect(1.U)
      dut.clock.step()
      dut.io.rawValid.poke(false.B)
      dut.io.owned.expect(true.B)

      raw(dut, "msettyp", rd = 0, rs1 = 0)
      dut.io.rawRs1.poke(ZttType.fp32.U)
      dut.io.rawIllegal.expect(false.B)
      dut.io.gprWen.expect(false.B)
      dut.clock.step()
      dut.io.rawValid.poke(false.B)

      raw(dut, "mgettyp", rd = 2, rs1 = 0)
      dut.io.rawIllegal.expect(false.B)
      dut.io.gprWen.expect(true.B)
      dut.io.gprAddr.expect(2.U)
      dut.io.gprData.expect(ZttType.fp32.U)
      dut.clock.step()

      raw(dut, "asettyp", rd = 1, rs1 = 0)
      dut.io.rawRs1.poke(ZttType.int32.U)
      dut.io.rawIllegal.expect(false.B)
      dut.clock.step()
      dut.io.rawValid.poke(false.B)

      raw(dut, "agettyp", rd = 3, rs1 = 1)
      dut.io.rawIllegal.expect(false.B)
      dut.io.gprWen.expect(true.B)
      dut.io.gprAddr.expect(3.U)
      dut.io.gprData.expect(ZttType.int32.U)
      dut.clock.step()

      raw(dut, "ame.release", rd = 0, rs1 = 0)
      dut.io.rawIllegal.expect(false.B)
      dut.io.gprWen.expect(false.B)
      dut.clock.step()
      dut.io.rawValid.poke(false.B)
      dut.io.owned.expect(false.B)
    }
  }
}
