// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttIssueTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttIssue"

  private def f32(x: Float): BigInt =
    BigInt(java.lang.Float.floatToIntBits(x) & 0xffffffffL)
  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (v, i) => (v & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def idle(dut: ZttIssue): Unit = {
    dut.io.msNonOff.poke(true.B)
    dut.io.issueValid.poke(false.B)
    dut.io.issueInstr.poke(0.U)
    dut.io.issueRs1.poke(0.U)
    dut.io.issueRs2.poke(0.U)
    dut.io.csrAddr.poke(0.U)
    dut.io.csrRen.poke(false.B)
    dut.io.csrWen.poke(false.B)
    dut.io.csrWdata.poke(0.U)
    dut.io.memReqReady.poke(false.B)
    dut.io.memRdata.poke(0.U)
    dut.io.dbgMWe.poke(false.B)
    dut.io.dbgMAddr.poke(0.U)
    dut.io.dbgMData.poke(0.U)
    dut.io.dbgMReadAddr.poke(0.U)
    dut.io.dbgMdReadAddr.poke(0.U)
    dut.clock.step()
  }

  private def send(dut: ZttIssue, name: String, rd: Int, rs1: Int, rs2: Int, xdata: BigInt = 0): Unit = {
    dut.io.issueInstr.poke((ZttDecode.byName(name).value | (BigInt(rd) << 7) |
      (BigInt(rs1) << 15) | (BigInt(rs2) << 20)).U)
    dut.io.issueRs1.poke(xdata.U)
    dut.io.issueRs2.poke(0.U)
    dut.io.issueValid.poke(true.B)
    while (!dut.io.issueReady.peek().litToBoolean) {
      dut.clock.step()
    }
    dut.clock.step()
    dut.io.issueValid.poke(false.B)
  }

  private def waitDone(dut: ZttIssue, mem: Boolean = false, label: String = ""): Unit = {
    var guard = 0
    while (dut.io.issueDone.peek().litValue == 0 && guard < 2000) {
      if (mem) {
        dut.io.memReqReady.poke(true.B)
        dut.io.memRdata.poke(0.U)
      }
      dut.clock.step()
      guard += 1
    }
    assert(dut.io.issueDone.peek().litToBoolean, s"issue did not complete: $label")
  }

  "single-issue interface" should "run management, math and memory instructions" in {
    test(new ZttIssue) { dut =>
      idle(dut)

      send(dut, "ame.acquire", rd = 1, rs1 = 0, rs2 = 0)
      waitDone(dut, label = "acquire")
      dut.io.gprWen.expect(true.B)
      dut.io.gprAddr.expect(1.U)
      dut.io.gprData.expect(1.U)
      dut.io.owned.expect(true.B)

      send(dut, "msettyp", rd = 0, rs1 = 0, rs2 = 0, xdata = ZttType.fp32)
      waitDone(dut, label = "msettyp0")
      send(dut, "msettyp", rd = 2, rs1 = 0, rs2 = 0, xdata = ZttType.fp32)
      waitDone(dut, label = "msettyp2")

      dut.io.dbgMWe.poke(true.B)
      dut.io.dbgMAddr.poke(0.U)
      dut.io.dbgMData.poke(pack((0 until 16).map(i => f32(i.toFloat))).U(512.W))
      dut.clock.step()
      dut.io.dbgMWe.poke(false.B)

      send(dut, "mexp2.ew", rd = 2, rs1 = 0, rs2 = 0)
      waitDone(dut, label = "mexp2")
      dut.io.dbgMReadAddr.poke(2.U)
      val rec = dut.io.dbgMReadData.peek().litValue
      val first = ((rec & BigInt("ffffffff", 16)).toInt)
      val expected = java.lang.Float.floatToIntBits(1.0f)
      assert(first == expected, s"mexp2 lane0=${first.toHexString} expected=${expected.toHexString}")

      send(dut, "msettyp", rd = 0, rs1 = 0, rs2 = 0, xdata = ZttType.int32)
      waitDone(dut, label = "msettyp-int")
      send(dut, "mls.rm", rd = 0, rs1 = 0, rs2 = 0, xdata = 0x1000)
      waitDone(dut, mem = true, label = "mls.rm")
      dut.io.dbgMReadAddr.poke(0.U)
      assert(dut.io.dbgMReadData.peek().litValue == 0, "memory load wrote unexpected data")

      send(dut, "ame.release", rd = 0, rs1 = 0, rs2 = 0)
      waitDone(dut, label = "release")
      dut.io.owned.expect(false.B)
    }
  }
}
