package xiangshan

import chisel3.stage.ChiselGeneratorAnnotation
import circt.stage.ChiselStage
import freechips.rocketchip.diplomacy.LazyModule
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.{XSTop, ZttConfig}

class XSTopNoZttElabTest extends AnyFlatSpec {
  private val baseConfig = new ZttConfig(1).alter((site, here, up) => {
    case XSTileKey => up(XSTileKey).map(_.copy(HasZtt = false))
  })
  implicit val p: Parameters = baseConfig.alterPartial({
    case XSCoreParamsKey => baseConfig(XSTileKey).head
  })

  "XSTop" should "elaborate without Ztt" in {
    val top = LazyModule(new XSTop())
    (new ChiselStage).execute(Array("--target", "chirrtl", "--target-dir", "build/xstop-noztt"), Seq(
      ChiselGeneratorAnnotation(() => top.module)
    ))
  }
}
