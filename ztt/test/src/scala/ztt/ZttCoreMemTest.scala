// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttCoreMemTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttCore memory path"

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
    dut.io.memReqReady.poke(true.B)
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

  "mls.rm through ZttCore" should "commit the loaded square into M" in {
    test(new ZttCore) { dut =>
      idle(dut)
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.xdata.poke(0.U)
      dut.clock.step()
      dut.io.cmd.poke(ZttState.cmdMsettyp)
      dut.io.idx.poke(0.U)
      dut.io.xdata.poke(ZttType.int32.U)
      dut.clock.step()
      dut.io.cmd.poke(0.U)

      val mem = collection.mutable.ArrayBuffer.fill(512)(BigInt(0))
      for (i <- 0 until 64) mem(64 + i) = BigInt(64 + i)
      dut.io.memInstr.poke((ZttDecode.byName("mls.rm").value | (BigInt(0) << 7)).U)
      dut.io.memRs1.poke(0x100.U)
      dut.io.memReqReady.poke(true.B)
      dut.io.memStart.poke(true.B)
      dut.clock.step()
      dut.io.memStart.poke(false.B)
      var guard = 0
      while (dut.io.memDone.peek().litValue == 0 && guard < 200) {
        if (dut.io.memReqValid.peek().litValue == 1 && dut.io.memReqWrite.peek().litValue == 0) {
          val a = dut.io.memReqAddr.peek().litValue.toInt
          dut.io.memRdata.poke(mem(a / 4).U(32.W))
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.memDone.expect(true.B)
      dut.clock.step()
      dut.io.dbgMReadAddr.poke(0.U)
      val expected = (0 until 16).map(i => BigInt(64 + i))
      dut.io.dbgMReadData.expect(pack(expected).U(512.W))
    }
  }
}
