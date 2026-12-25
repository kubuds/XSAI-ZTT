// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttCoreMathTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttCore math path"

  private def f32(x: Float): BigInt =
    BigInt(java.lang.Float.floatToIntBits(x)) & BigInt("ffffffff", 16)

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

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

  "mrec through ZttCore" should "write the result into M" in {
    test(new ZttCore) { dut =>
      idle(dut)
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.xdata.poke(0.U)
      dut.clock.step()
      for (i <- Seq(0, 2)) {
        dut.io.cmd.poke(ZttState.cmdMsettyp)
        dut.io.idx.poke(i.U)
        dut.io.xdata.poke(ZttType.fp32.U)
        dut.clock.step()
      }
      dut.io.cmd.poke(0.U)

      val src = Seq(2.0f, 4.0f, -2.0f, 0.5f, 1.0f, -1.0f, 0.25f, 8.0f,
        16.0f, 3.0f, -3.0f, 0.125f, 0.0625f, 5.0f, -5.0f, 32.0f)
      dut.io.dbgMWe.poke(true.B)
      dut.io.dbgMAddr.poke(0.U)
      dut.io.dbgMData.poke(pack(src.map(f32)).U(512.W))
      dut.clock.step()
      dut.io.dbgMWe.poke(false.B)

      dut.io.mathInstr.poke((ZttDecode.byName("mrec.ew").value | (BigInt(2) << 7) | (BigInt(0) << 15)).U)
      dut.io.mathStart.poke(true.B)
      dut.clock.step()
      dut.io.mathStart.poke(false.B)
      var guard = 0
      while (dut.io.mathDone.peek().litValue == 0 && guard < 1000) {
        dut.clock.step()
        guard += 1
      }
      dut.io.mathDone.expect(true.B)
      dut.clock.step()
      dut.io.dbgMReadAddr.poke(2.U)
      val expected = src.map(x => f32(1.0f / x))
      dut.io.dbgMReadData.expect(pack(expected).U(512.W))
    }
  }
}
