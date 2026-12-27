package xiangshan

import chisel3.stage.ChiselGeneratorAnnotation
import circt.stage.ChiselStage
import freechips.rocketchip.diplomacy.LazyModule
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.{XSTop, ZttDifftestConfig}

class ZttDifftestTopElabTest extends AnyFlatSpec {
  private val config = new ZttDifftestConfig(1)
  implicit val p: Parameters = config.alterPartial({
    case XSCoreParamsKey => config(XSTileKey).head
  })

  "XSTop" should "elaborate with Difftest enabled" in {
    val top = LazyModule(new XSTop())
    (new ChiselStage).execute(Array("--target", "chirrtl", "--target-dir", "build/ztt-difftest-top"), Seq(
      ChiselGeneratorAnnotation(() => top.module)
    ))
  }
}
