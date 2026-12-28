package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.{ZttDecode, ZttType}

class ZttUnIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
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

  private def csrRaw(rd: Int, addr: Int, rs1: Int, f3: Int): BigInt =
    (BigInt(addr) << 20) | (BigInt(rs1) << 15) | (BigInt(f3) << 12) | (BigInt(rd) << 7) | 0x73

  "ZttFU" should "set amestatus.UN for a mismatched datatype tuple" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      val (status, wen) = issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      assert(status == 1 && wen, s"acquire status=$status wen=$wen")
      issueRaw(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.int32)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(1) << 7), rs1 = ZttType.fp32)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.int32)
      val (_, addWen) = issueRaw(dut, ZttDecode.byName("madd.ew").value | (BigInt(2) << 7) | (BigInt(1) << 20))
      assert(!addWen, "mismatched madd.ew should not write its destination")
      val (un, unWen) = issueRaw(dut, csrRaw(rd = 2, addr = 0x800, rs1 = 0, f3 = 2))
      assert(unWen, "amestatus read should write GPR")
      assert(un == 1, s"amestatus.UN=${un.toString(16)}")
      val (m2, readWen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15))
      assert(readWen, "destination read should write GPR")
      assert(m2 == 0, s"mismatched destination was modified: ${m2.toString(16)}")
    }
  }
}
