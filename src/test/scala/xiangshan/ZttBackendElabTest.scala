package xiangshan

import chisel3.stage.ChiselGeneratorAnnotation
import circt.stage.ChiselStage
import freechips.rocketchip.diplomacy.LazyModule
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.Backend
import xiangshan.backend.regfile.IntPregParams

class ZttBackendElabTest extends AnyFlatSpec {
  private val zttConfig = new ZttConfig(1)
  private val zttCoreParams = zttConfig(XSTileKey).head.copy(
    intPreg = IntPregParams(numEntries = 64, numRead = Some(14), numWrite = Some(8))
  )
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttCoreParams
  })

  "Backend" should "elaborate with a Ztt execute unit" in {
    val backend = LazyModule(new Backend(p(XSCoreParamsKey).backendParams)(p))
    (new ChiselStage).execute(Array("--target", "systemverilog", "--target-dir", "build/ztt-backend"), Seq(
      ChiselGeneratorAnnotation(() => backend.module)
    ))
  }
}
