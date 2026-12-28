package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.{ZttDecode, ZttType}

class ZttMinMaxIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  private def issueRaw(dut: ZttFU, raw: BigInt, rs1: BigInt = 0, rs2: BigInt = 0): (BigInt, Boolean) = {
    dut.io.in.valid.poke(true.B)
    dut.io.out.ready.poke(true.B)
    dut.io.flush.valid.poke(false.B)
    dut.io.in.bits.ctrl.rfWen.get.poke(true.B)
    dut.io.in.bits.data.src(0).poke(rs1.U)
    dut.io.in.bits.data.src(1).poke(rs2.U)
    dut.io.in.bits.data.imm.poke(raw.U)
    while (!dut.io.in.ready.peek().litToBoolean) {
      dut.clock.step()
    }
    dut.clock.step()
    dut.io.in.valid.poke(false.B)
    var guard = 0
    while (dut.io.out.valid.peek().litValue == 0 && guard < 50) {
      dut.clock.step()
      guard += 1
    }
    assert(dut.io.out.valid.peek().litToBoolean, "ZttFU did not produce a result")
    val data = dut.io.out.bits.res.data.peek().litValue
    val wen = dut.io.out.bits.ctrl.rfWen.get.peek().litToBoolean
    dut.clock.step()
    (data, wen)
  }

  private def readPos(dut: ZttFU, pos: BigInt): BigInt = {
    val (value, wen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15), rs1 = pos)
    assert(wen, "min/max result read should write GPR")
    value
  }

  "ZttFU" should "execute elementwise signed max and min" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      for (m <- 0 to 2) {
        issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(m) << 7), rs1 = ZttType.int32)
      }
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = 1)
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 1, rs2 = BigInt("fffffffb", 16))
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value | (BigInt(1) << 7), rs1 = 0, rs2 = 3)
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value | (BigInt(1) << 7), rs1 = 1, rs2 = BigInt("fffffffe", 16))
      issueRaw(dut, ZttDecode.byName("mmax.ew").value | (BigInt(2) << 7) | (BigInt(1) << 20))
      val max0 = readPos(dut, 0)
      val max1 = readPos(dut, 1)
      assert(max0 == 3 && max1 == BigInt("fffffffe", 16), s"mmax got $max0,$max1")
      issueRaw(dut, ZttDecode.byName("mmin.ew").value | (BigInt(2) << 7) | (BigInt(1) << 20))
      val min0 = readPos(dut, 0)
      val min1 = readPos(dut, 1)
      assert(min0 == 1 && min1 == BigInt("fffffffb", 16), s"mmin got $min0,$min1")
    }
  }
}
