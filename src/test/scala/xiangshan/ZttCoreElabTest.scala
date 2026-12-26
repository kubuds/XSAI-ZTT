package xiangshan

import chisel3._
import freechips.rocketchip.diplomacy.{BindingScope, LazyModule, LazyModuleImp}
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig

class ZttCoreScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  val core = LazyModule(new XSCore())
  lazy val module = new LazyModuleImp(this) {
    val io = IO(new Bundle {})
  }
}

class ZttCoreElabTest extends AnyFlatSpec {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "XSCore" should "construct its DTS resource bindings inside a BindingScope" in {
    val scope = LazyModule(new ZttCoreScope()(p))
    assert(scope.core.memBlock != null)
  }
}
