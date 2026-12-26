package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.decode.DecodeUnit
import xiangshan.backend.fu.FuType
import ztt.ZttDecode

class ZttDecodeAllTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "XSAI Ztt decode"

  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "DecodeUnit" should "route every v0.6 encoding to FuType.ztt with IMM_ZTT" in {
    test(new DecodeUnit()) { dut =>
      ZttDecode.entries.foreach { e =>
        dut.io.enq.ctrlFlow.instr.poke(e.value.U)
        dut.io.deq.decodedInst.fuType.expect(FuType.ztt.ohid.U)
        dut.io.deq.decodedInst.selImm.expect(SelImm.IMM_ZTT)
        dut.io.deq.decodedInst.imm.expect(e.value.U)
      }
    }
  }
}
