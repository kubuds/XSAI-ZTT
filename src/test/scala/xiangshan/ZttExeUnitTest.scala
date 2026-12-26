package xiangshan

import chisel3.stage.ChiselGeneratorAnnotation
import freechips.rocketchip.diplomacy.LazyModule
import circt.stage.ChiselStage
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import utility.{LogUtilsOptionsKey, PerfCounterOptionsKey}
import xiangshan.backend.datapath.RdConfig._
import xiangshan.backend.datapath.WbConfig._
import xiangshan.backend.exu.{ExeUnit, ExeUnitParams}
import xiangshan.backend.fu.FuConfig._
import xiangshan.backend.issue.{IntScheduler, SchedulerType}

class ZttExeUnitTest extends AnyFlatSpec {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })
  implicit val schdType: SchedulerType = IntScheduler()

  "FuConfig.ZttCfg" should "use uncertain latency" in {
    assert(ZttCfg.latency.latencyVal.isEmpty, s"ZttCfg latency=${ZttCfg.latency.latencyVal}")
  }

  "ZttConfig" should "provide the execute-unit configuration keys" in {
    assert(!p(LogUtilsOptionsKey).enableDebug)
    assert(!p(PerfCounterOptionsKey).enablePerfPrint)
    assert(!p(DebugOptionsKey).EnablePerfDebug)
  }

  "BJU3 execute unit" should "elaborate with ZttCfg" in {
    val params = ExeUnitParams(
      "BJU3",
      Seq(CsrCfg, FenceCfg, DivCfg, ZttCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))
    (new ChiselStage).execute(Array("--target", "systemverilog", "--target-dir", "build/ztt-exeunit"), Seq(
      ChiselGeneratorAnnotation(() => exu.module)
    ))
  }
}
