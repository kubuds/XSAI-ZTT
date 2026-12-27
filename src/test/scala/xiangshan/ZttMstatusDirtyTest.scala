package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.NewCSR.MstatusModule

class ZttMstatusDirtyTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "MstatusModule" should "mark MS dirty on a Ztt commit" in {
    test(new MstatusModule) { dut =>
      dut.w.wen.poke(true.B)
      dut.w.wdata.poke((BigInt(1) << 25).U)
      dut.clock.step()
      dut.w.wen.poke(false.B)
      assert(dut.mstatus.MS.peek().litValue == 1)
      dut.robCommit.msDirty.poke(true.B)
      dut.clock.step()
      assert(dut.mstatus.MS.peek().litValue == 3)
    }
  }
}
