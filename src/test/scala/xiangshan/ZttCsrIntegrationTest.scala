package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.ZttDecode

class ZttCsrIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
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

  "ZttFU" should "read capability CSRs and update amexsat" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      val (status, wen) = issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      assert(status == 1 && wen, s"acquire status=$status wen=$wen")
      val (n, nWen) = issueRaw(dut, csrRaw(rd = 2, addr = 0xCC0, rs1 = 0, f3 = 2))
      assert(nWen && n == 4, s"amenlen=${n.toString(16)}")
      val (udsz, udszWen) = issueRaw(dut, csrRaw(rd = 2, addr = 0xCC1, rs1 = 0, f3 = 2))
      assert(udszWen && udsz == 32, s"ameudsz=${udsz.toString(16)}")
      issueRaw(dut, csrRaw(rd = 2, addr = 0xCC5, rs1 = 1, f3 = 1), rs1 = 1)
      val (xsat, xsatWen) = issueRaw(dut, csrRaw(rd = 2, addr = 0xCC5, rs1 = 0, f3 = 2))
      assert(xsatWen && xsat == 1, s"amexsat=${xsat.toString(16)}")
    }
  }

  "ZttFU" should "treat a non-zero CSRRS rs1 field as a write" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      val (status, wen) = issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      assert(status == 1 && wen, s"acquire status=$status wen=$wen")
      // rs1 field is x1 (a write attempt) even though X[1] is zero.
      issueRaw(dut, csrRaw(rd = 2, addr = 0xCC0, rs1 = 1, f3 = 2), rs1 = 0)
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "CSRRS write attempt to read-only amenlen should be illegal")
    }
  }

  "ZttFU" should "reject writes to read-only capability CSRs" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      val (status, wen) = issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      assert(status == 1 && wen, s"acquire status=$status wen=$wen")
      issueRaw(dut, csrRaw(rd = 2, addr = 0xCC0, rs1 = 1, f3 = 1), rs1 = 1)
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "write to read-only amenlen should be illegal")
      issueRaw(dut, csrRaw(rd = 2, addr = 0xCC1, rs1 = 1, f3 = 1), rs1 = 1)
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "write to read-only ameudsz should be illegal")
    }
  }
}
