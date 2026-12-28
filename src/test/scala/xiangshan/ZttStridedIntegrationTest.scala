package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.{ZttDecode, ZttType}

class ZttStridedIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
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
    while (dut.io.out.valid.peek().litValue == 0 && guard < 80) {
      dut.clock.step()
      guard += 1
    }
    assert(dut.io.out.valid.peek().litToBoolean, "ZttFU did not produce a result")
    val data = dut.io.out.bits.res.data.peek().litValue
    val wen = dut.io.out.bits.ctrl.rfWen.get.peek().litToBoolean
    dut.clock.step()
    (data, wen)
  }

  "ZttFU" should "round-trip a strided M register transfer" in {
    val localCfg = FuConfig.ZttCfg.copy(name = "zttLocalMemStrided", zttLocalMem = true, zttExternalMemPort = false)
    test(new ZttFU(localCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      issueRaw(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.int32)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.int32)
      for ((pos, value) <- Seq(0 -> BigInt("11", 16), 4 -> BigInt("33", 16), 15 -> BigInt("99", 16))) {
        issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = pos, rs2 = value)
      }
      issueRaw(dut, ZttDecode.byName("mss.st").value, rs1 = 0, rs2 = 32)
      issueRaw(dut, ZttDecode.byName("mls.st").value | (BigInt(2) << 7), rs1 = 0, rs2 = 32)
      for ((pos, expected) <- Seq(0 -> BigInt("11", 16), 4 -> BigInt("33", 16), 15 -> BigInt("99", 16))) {
        val (value, wen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15), rs1 = pos)
        assert(wen, "strided result read should write GPR")
        assert(value == expected, s"strided pos=$pos got=${value.toString(16)} expected=${expected.toString(16)}")
      }
    }
  }
}
