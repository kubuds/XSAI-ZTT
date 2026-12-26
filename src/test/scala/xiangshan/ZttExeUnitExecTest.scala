package xiangshan

import chisel3._
import chiseltest._
import freechips.rocketchip.diplomacy.LazyModule
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.datapath.RdConfig._
import xiangshan.backend.datapath.WbConfig._
import xiangshan.backend.exu.{ExeUnit, ExeUnitParams}
import xiangshan.backend.fu.FuConfig._
import xiangshan.backend.fu.FuType
import xiangshan.backend.issue.{IntScheduler, SchedulerType}
import ztt.ZttDecode

class ZttExeUnitExecTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })
  implicit val schdType: SchedulerType = IntScheduler()

  "multi-FU ExeUnit" should "execute ame.acquire with ZttCfg beside AluCfg" in {
    val params = ExeUnitParams(
      "ZTT0",
      Seq(AluCfg, ZttCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))
    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      val raw = ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)
      dut.io.in.valid.poke(false.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke(raw.U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)
      var guard = 0
      var cycles = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        dut.clock.step()
        guard += 1
        cycles += 1
      }
      assert(dut.io.out.valid.peek().litToBoolean, "multi-FU Ztt instruction did not complete")
      println(s"[ztt-exeunit-bench] multi-fu acquire=$cycles")
      dut.io.out.bits.data(0).expect(1.U)
      dut.io.out.bits.intWen.get.expect(true.B)
    }
  }

  "Ztt ExeUnit" should "execute ame.acquire through a single-FU execute unit" in {
    val params = ExeUnitParams(
      "ZTT0",
      Seq(ZttCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))
    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      val raw = ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)
      dut.io.in.valid.poke(false.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke(raw.U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)
      var guard = 0
      var cycles = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        dut.clock.step()
        guard += 1
        cycles += 1
      }
      assert(dut.io.out.valid.peek().litToBoolean, "Ztt ExeUnit did not complete")
      println(s"[ztt-exeunit-bench] single-fu acquire=$cycles")
      dut.io.out.bits.data(0).expect(1.U)
      dut.io.out.bits.intWen.get.expect(true.B)
    }
  }
}
