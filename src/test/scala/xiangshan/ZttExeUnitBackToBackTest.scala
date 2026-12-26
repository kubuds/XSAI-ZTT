package xiangshan

import chisel3._
import chiseltest._
import freechips.rocketchip.diplomacy.LazyModule
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.datapath.RdConfig._
import xiangshan.backend.datapath.WbConfig._
import xiangshan.backend.exu.{ExeUnit, ExeUnitImp, ExeUnitParams}
import xiangshan.backend.fu.FuConfig._
import xiangshan.backend.fu.FuType
import xiangshan.backend.issue.{IntScheduler, SchedulerType}
import ztt.{ZttDecode, ZttType}

class ZttExeUnitBackToBackTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })
  implicit val schdType: SchedulerType = IntScheduler()

  "Ztt ExeUnit" should "issue a sequence of Ztt operations back-to-back" in {
    val params = ExeUnitParams(
      "ZTT0",
      Seq(ZttCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    def issue(dut: ExeUnitImp, raw: BigInt, rs1: BigInt = 0, rs2: BigInt = 0): (BigInt, Boolean) = {
      dut.io.in.valid.poke(true.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(rs1.U)
      dut.io.in.bits.src(1).poke(rs2.U)
      dut.io.in.bits.imm.poke(raw.U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)
      var guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 100) {
        dut.clock.step()
        guard += 1
      }
      assert(dut.io.out.valid.peek().litToBoolean, "Ztt ExeUnit did not complete")
      val data = dut.io.out.bits.data(0).peek().litValue
      val wen = dut.io.out.bits.intWen.get.peek().litToBoolean
      dut.clock.step()
      (data, wen)
    }

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      val (status, statusWen) = issue(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      assert(status == 1 && statusWen, s"acquire status=$status wen=$statusWen")
      val (_, setWen) = issue(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.int32)
      assert(!setWen, "msettyp should not write GPR")
      val (typ, typWen) = issue(dut, ZttDecode.byName("mgettyp").value | (BigInt(2) << 7) | (BigInt(0) << 15))
      assert(typWen && typ == ZttType.int32, s"mgettyp typ=${typ.toString(16)} wen=$typWen")
      issue(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = BigInt("1234", 16))
      val (value, readWen) = issue(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7))
      assert(readWen && value == BigInt("1234", 16), s"mmove roundtrip value=${value.toString(16)} wen=$readWen")
    }
  }
}
