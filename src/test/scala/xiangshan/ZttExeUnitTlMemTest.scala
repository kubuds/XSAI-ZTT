package xiangshan

import chisel3._
import chisel3.util._
import chiseltest._
import freechips.rocketchip.diplomacy.{AddressSet, BindingScope, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink.{TLBuffer, TLRAM}
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.Bundles.{ExuInput, ExuOutput}
import xiangshan.backend.datapath.RdConfig._
import xiangshan.backend.datapath.WbConfig._
import xiangshan.backend.exu.{ExeUnit, ExeUnitParams}
import xiangshan.backend.fu.FuConfig._
import xiangshan.backend.fu.FuType
import xiangshan.backend.issue.{IntScheduler, SchedulerType}
import xiangshan.mem.ZttMemEngine
import ztt.{ZttDecode, ZttType}

class ZttExeUnitTlMemScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  implicit val schdType: SchedulerType = IntScheduler()
  val exuParams = ExeUnitParams(
    "ZTT0",
    Seq(ZttCfg),
    Seq(IntWB(port = 4, 1)),
    Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
  )
  exuParams.backendParam = p(XSCoreParamsKey).backendParams
  val exu = LazyModule(new ExeUnit(exuParams)(p))
  val engine = LazyModule(new ZttMemEngine())
  val ram = LazyModule(new TLRAM(
    AddressSet(0x80000000L, 0xfff),
    cacheable = false,
    executable = false,
    beatBytes = 8
  ))
  ram.node := TLBuffer() := engine.node

  lazy val module = new ZttExeUnitTlMemScopeModule(this)
}

class ZttExeUnitTlMemScopeModule(outer: ZttExeUnitTlMemScope) extends LazyModuleImp(outer) {
  val io = IO(new Bundle {
    val in = Flipped(DecoupledIO(new ExuInput(outer.exuParams, hasCopySrc = true)))
    val out = DecoupledIO(new ExuOutput(outer.exuParams))
  })
  val exu = outer.exu.module
  val eng = outer.engine.module
  val _ = outer.ram.module
  eng.pmpFail := false.B
  exu.io.flush.valid := false.B
  exu.io.flush.bits := 0.U.asTypeOf(exu.io.flush.bits)
  exu.io.in <> io.in
  io.out <> exu.io.out
  val zttMem = exu.io.zttMem.get
  eng.io.reqValid := zttMem.reqValid
  eng.io.reqWrite := zttMem.reqWrite
  eng.io.reqAddr := zttMem.reqAddr
  eng.io.reqWdata := zttMem.reqWdata
  zttMem.reqReady := eng.io.reqReady
  zttMem.rdata := eng.io.rdata
  zttMem.reqPageFault := eng.io.reqPageFault
  zttMem.reqAccessFault := eng.io.reqAccessFault
  zttMem.reqGuestPageFault := eng.io.reqGuestPageFault
}

class ZttExeUnitTlMemTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "Ztt ExeUnit" should "round-trip 1r memory through the TL engine" in {
    val scope = LazyModule(new ZttExeUnitTlMemScope()(p))
    test(scope.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)

      def issue(raw: BigInt, rs1: BigInt = 0, rs2: BigInt = 0): (BigInt, Boolean) = {
        dut.io.in.valid.poke(true.B)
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
        while (dut.io.out.valid.peek().litValue == 0 && guard < 300) {
          dut.clock.step()
          guard += 1
        }
        assert(dut.io.out.valid.peek().litToBoolean, "Ztt ExeUnit did not complete")
        val data = dut.io.out.bits.data(0).peek().litValue
        val wen = dut.io.out.bits.intWen.get.peek().litToBoolean
        dut.clock.step()
        (data, wen)
      }

      issue(ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      issue(ZttDecode.byName("msettyp").value, rs1 = ZttType.int32)
      issue(ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.int32)
      issue(ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = BigInt("11223344", 16))
      issue(ZttDecode.byName("mmove32.m.x").value, rs1 = 15, rs2 = BigInt("99aabbcc", 16))
      issue(ZttDecode.byName("mss.1r").value, rs1 = BigInt("80000000", 16))
      issue(ZttDecode.byName("mls.1r").value | (BigInt(2) << 7), rs1 = BigInt("80000000", 16))
      for ((pos, expected) <- Seq(0 -> BigInt("11223344", 16), 15 -> BigInt("99aabbcc", 16))) {
        val (value, wen) = issue(ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15), rs1 = pos)
        assert(wen, "1r result read should write GPR")
        assert(value == expected, s"ExeUnit TL memory pos=$pos got=${value.toString(16)} expected=${expected.toString(16)}")
      }
    }
  }
}
