package xiangshan

import chisel3._
import chisel3.util._
import chiseltest._
import freechips.rocketchip.diplomacy.{AddressSet, BindingScope, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink.{TLBuffer, TLRAM}
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.FuConfig
import xiangshan.backend.fu.wrapper.ZttFU
import xiangshan.mem.ZttMemEngine
import ztt.{ZttDecode, ZttType}

class ZttMemPathScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  val cfg = FuConfig.ZttCfg
  val engine = LazyModule(new ZttMemEngine())
  val ram = LazyModule(new TLRAM(
    AddressSet(0x80000000L, 0xfff),
    cacheable = false,
    executable = false,
    beatBytes = 8
  ))
  ram.node := TLBuffer() := engine.node

  lazy val module = new ZttMemPathScopeModule(this)
}

class ZttMemPathScopeModule(outer: ZttMemPathScope) extends LazyModuleImp(outer) {
  val io = IO(new Bundle {
    val in = Flipped(DecoupledIO(new xiangshan.backend.fu.FuncUnitInput(outer.cfg)))
    val out = DecoupledIO(new xiangshan.backend.fu.FuncUnitOutput(outer.cfg))
  })
  val fu = Module(new ZttFU(outer.cfg).suggestName("ztt-path"))
  val eng = outer.engine.module
  val _ = outer.ram.module
  eng.pmpFail := false.B
  fu.io.flush.valid := false.B
  fu.io.flush.bits := 0.U.asTypeOf(fu.io.flush.bits)
  fu.io.in <> io.in
  io.out <> fu.io.out
  eng.io.reqValid := fu.io.zttMem.get.reqValid
  eng.io.reqWrite := fu.io.zttMem.get.reqWrite
  eng.io.reqAddr := fu.io.zttMem.get.reqAddr
  eng.io.reqWdata := fu.io.zttMem.get.reqWdata
  fu.io.zttMem.get.reqReady := eng.io.reqReady
  fu.io.zttMem.get.rdata := eng.io.rdata
  fu.io.zttMem.get.reqPageFault := eng.io.reqPageFault
  fu.io.zttMem.get.reqAccessFault := eng.io.reqAccessFault
  fu.io.zttMem.get.reqGuestPageFault := eng.io.reqGuestPageFault
}

class ZttMemPathIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ZttFU" should "round-trip a 1r register through the TL memory engine" in {
    val scope = LazyModule(new ZttMemPathScope()(p))
    test(scope.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)

      def issue(raw: BigInt, rs1: BigInt = 0, rs2: BigInt = 0): (BigInt, Boolean, Int) = {
        dut.io.in.valid.poke(true.B)
        dut.io.in.bits.ctrl.fuOpType.poke(0.U)
        dut.io.in.bits.ctrl.pdest.poke(1.U)
        dut.io.in.bits.ctrl.rfWen.get.poke(true.B)
        dut.io.in.bits.data.imm.poke(raw.U)
        dut.io.in.bits.data.src(0).poke(rs1.U)
        dut.io.in.bits.data.src(1).poke(rs2.U)
        while (!dut.io.in.ready.peek().litToBoolean) {
          dut.clock.step()
        }
        dut.clock.step()
        dut.io.in.valid.poke(false.B)
        var guard = 0
        var cycles = 1
        while (dut.io.out.valid.peek().litValue == 0 && guard < 300) {
          dut.clock.step()
          guard += 1
          cycles += 1
        }
        assert(dut.io.out.valid.peek().litToBoolean, "ZttFU did not complete")
        val data = dut.io.out.bits.res.data.peek().litValue
        val wen = dut.io.out.bits.ctrl.rfWen.get.peek().litToBoolean
        dut.clock.step()
        (data, wen, cycles)
      }

      issue(ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      issue(ZttDecode.byName("msettyp").value, rs1 = ZttType.int32)
      issue(ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.int32)
      issue(ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = BigInt("11223344", 16))
      issue(ZttDecode.byName("mmove32.m.x").value, rs1 = 15, rs2 = BigInt("99aabbcc", 16))
      val (_, _, storeCycles) = issue(ZttDecode.byName("mss.1r").value, rs1 = BigInt("80000000", 16))
      val (_, _, loadCycles) = issue(ZttDecode.byName("mls.1r").value | (BigInt(2) << 7), rs1 = BigInt("80000000", 16))
      println(s"[ztt-mem-path-bench] mss.1r=$storeCycles mls.1r=$loadCycles")
      for ((pos, expected) <- Seq(0 -> BigInt("11223344", 16), 15 -> BigInt("99aabbcc", 16))) {
        val (value, wen, _) = issue(ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15), rs1 = pos)
        assert(wen, "1r result read should write GPR")
        assert(value == expected, s"memory path pos=$pos got=${value.toString(16)} expected=${expected.toString(16)}")
      }
    }
  }
}
