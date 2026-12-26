package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.decode.DecodeUnit
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU

class ZttIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "Ztt XSAI integration"

  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ZttFU" should "elaborate as an XSAI functional unit" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      dut.clock.step()
    }
  }

  "DecodeUnit" should "elaborate with the Ztt decode table" in {
    test(new DecodeUnit()) { dut =>
      dut.clock.step()
    }
  }
}
