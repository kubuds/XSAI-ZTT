// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttCoreTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttCore"

  private def op3(funct7: Int, ms2: Int, rs1: Int, md: Int): BigInt =
    (BigInt(funct7) << 25) | (BigInt(ms2) << 20) | (BigInt(rs1) << 15) |
      (BigInt(md) << 7) | BigInt(0x2b)

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt(0xffffffffL)) << (32 * i) }.sum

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

  "register-to-register madd" should "flow from state through decode/ALU back to state" in {
    test(new ZttCore) { dut =>
      idle(dut)
      // Acquire ownership through the command path.
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.xdata.poke(0.U)
      dut.clock.step()
      dut.io.cmd.poke(0.U)

      // Set int32 types for M0, M1, M2.
      for (i <- 0 until 3) {
        dut.io.cmd.poke(ZttState.cmdMsettyp)
        dut.io.idx.poke(i.U)
        dut.io.xdata.poke(ZttType.int32.U)
        dut.clock.step()
      }
      dut.io.cmd.poke(0.U)

      // Seed M0 and M1 after setting types (msettyp clears the register).
      val a = (0 until 16).map(i => BigInt(i + 1))
      val b = (0 until 16).map(i => BigInt(10 + i))
      dut.io.dbgMWe.poke(true.B)
      dut.io.dbgMAddr.poke(0.U)
      dut.io.dbgMData.poke(pack(a).U(512.W))
      dut.clock.step()
      dut.io.dbgMAddr.poke(1.U)
      dut.io.dbgMData.poke(pack(b).U(512.W))
      dut.clock.step()
      dut.io.dbgMWe.poke(false.B)

      // madd.ew md=2, ms1=0, ms2=1
      dut.io.rawValid.poke(true.B)
      dut.io.rawInstr.poke(op3(0x02, 1, 0, 2).U)
      dut.io.rawIllegal.expect(false.B)
      dut.io.rawUnSet.expect(false.B)
      dut.clock.step()
      dut.io.rawValid.poke(false.B)

      dut.io.dbgMReadAddr.poke(2.U)
      dut.io.dbgMReadData.expect(pack(a.zip(b).map { case (x, y) => (x + y) & BigInt(0xffffffffL) }).U(512.W))
    }
  }
}
