package xiangshan

import chisel3.stage.ChiselGeneratorAnnotation
import circt.stage.ChiselStage
import freechips.rocketchip.diplomacy.LazyModule
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.{XSTop, ZttConfig}

class ZttTopElabTest extends AnyFlatSpec {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "XSTop" should "elaborate with ZttConfig" in {
    val top = LazyModule(new XSTop())
    (new ChiselStage).execute(Array("--target", "chirrtl", "--target-dir", "build/ztt-top"), Seq(
      ChiselGeneratorAnnotation(() => top.module)
    ))
  }
}
