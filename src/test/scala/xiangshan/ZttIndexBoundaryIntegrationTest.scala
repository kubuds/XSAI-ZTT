package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.{ZttDecode, ZttType}

class ZttIndexBoundaryIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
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

  "ZttFU" should "reject out-of-range M and Acc indices" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))

      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(16) << 7), rs1 = ZttType.int32)
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "msettyp with M16 must be illegal in the 16-M baseline")

      issueRaw(dut, ZttDecode.byName("mgettyp").value | (BigInt(16) << 15))
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "mgettyp from M16 must be illegal in the 16-M baseline")

      issueRaw(dut, ZttDecode.byName("asettyp").value | (BigInt(4) << 7), rs1 = ZttType.int32)
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "asettyp with Acc4 must be illegal in the 4-Acc baseline")

      issueRaw(dut, ZttDecode.byName("agettyp").value | (BigInt(4) << 15))
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "agettyp from Acc4 must be illegal in the 4-Acc baseline")
    }
  }
}
