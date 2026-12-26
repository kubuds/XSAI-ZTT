package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.{ZttDecode, ZttType}

class ZttPackIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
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

  "ZttFU" should "unpack a packed int8 slot into int32 elements" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      issueRaw(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.int8)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.int32)
      // msettyp clears its target M register, so configure types before seeding.
      // M0 slot 1 is bytes 16..31: 0x80..0x8f, stored as little-endian words.
      for ((pos, value) <- Seq(4 -> BigInt("83828180", 16), 5 -> BigInt("87868584", 16),
        6 -> BigInt("8b8a8988", 16), 7 -> BigInt("8f8e8d8c", 16))) {
        issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = pos, rs2 = value)
      }
      // munpack.ew.x md=2, rs1 value=1, packed source ms2=0
      issueRaw(dut, ZttDecode.byName("munpack.ew.x").value | (BigInt(2) << 7), rs1 = 1)
      for ((pos, expected) <- Seq(0 -> BigInt("ffffff80", 16), 1 -> BigInt("ffffff81", 16),
        8 -> BigInt("ffffff88", 16), 15 -> BigInt("ffffff8f", 16))) {
        val (value, wen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 20), rs1 = pos)
        assert(wen, "munpack result read should write GPR")
        assert(value == expected, s"munpack pos=$pos got=${value.toString(16)} expected=${expected.toString(16)}")
      }
    }
  }
}
