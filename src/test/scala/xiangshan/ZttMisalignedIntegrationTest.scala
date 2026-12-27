package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.ZttDecode

class ZttMisalignedIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  private def issueRaw(dut: ZttFU, raw: BigInt, rs1: BigInt = 0): (BigInt, Boolean) = {
    dut.io.in.valid.poke(true.B)
    dut.io.out.ready.poke(true.B)
    dut.io.flush.valid.poke(false.B)
    dut.io.in.bits.ctrl.rfWen.get.poke(true.B)
    dut.io.in.bits.data.src(0).poke(rs1.U)
    dut.io.in.bits.data.src(1).poke(0.U)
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

  "ZttFU" should "report load and store address-misaligned exceptions" in {
    val cfg = FuConfig.ZttCfg.copy(name = "zttLocalMemMisaligned", zttLocalMem = true, zttExternalMemPort = false)
    test(new ZttFU(cfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      issueRaw(dut, ZttDecode.byName("mls.1r").value | (BigInt(1) << 7), rs1 = BigInt("80000001", 16))
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.loadAddrMisaligned).peek().litToBoolean,
        "misaligned 1r load must set loadAddrMisaligned")
      issueRaw(dut, ZttDecode.byName("mss.1r").value, rs1 = BigInt("80000001", 16))
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.storeAddrMisaligned).peek().litToBoolean,
        "misaligned 1r store must set storeAddrMisaligned")
    }
  }
}
