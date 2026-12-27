package xiangshan

import chisel3._
import chiseltest._
import freechips.rocketchip.diplomacy.{AddressSet, BindingScope, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink.TLBuffer
import freechips.rocketchip.devices.tilelink.{DevNullParams, TLError}
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.mem.ZttMemEngine

class ZttTlDeniedScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  val engine = LazyModule(new ZttMemEngine())
  val error = LazyModule(new TLError(
    DevNullParams(Seq(AddressSet(0, 0xfff)), maxAtomic = 8, maxTransfer = 256)
  ))
  error.node := TLBuffer() := engine.node
  lazy val module = new ZttTlDeniedScopeModule(this)
}

class ZttTlDeniedScopeModule(outer: ZttTlDeniedScope) extends LazyModuleImp(outer) {
  val io = IO(new Bundle {
    val reqValid = Input(Bool())
    val reqWrite = Input(Bool())
    val reqAddr = Input(UInt(64.W))
    val reqWdata = Input(UInt(32.W))
    val reqReady = Output(Bool())
    val rdata = Output(UInt(32.W))
    val accessFault = Output(Bool())
  })
  val eng = outer.engine.module
  val _ = outer.error.module
  eng.io.reqValid := io.reqValid
  eng.io.reqWrite := io.reqWrite
  eng.io.reqAddr := io.reqAddr
  eng.io.reqWdata := io.reqWdata
  eng.pmpFail := false.B
  io.reqReady := eng.io.reqReady
  io.rdata := eng.io.rdata
  io.accessFault := eng.io.reqAccessFault
}

class ZttTlDeniedTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ZttMemEngine" should "turn a TL denied response into an access fault" in {
    val scope = LazyModule(new ZttTlDeniedScope()(p))
    test(scope.module) { dut =>
      dut.io.reqValid.poke(false.B)
      dut.io.reqWrite.poke(false.B)
      dut.io.reqAddr.poke(0x1000.U)
      dut.io.reqWdata.poke(0.U)

      dut.io.reqValid.poke(true.B)
      var guard = 0
      while (!dut.io.accessFault.peek().litToBoolean && guard < 500) {
        dut.clock.step()
        guard += 1
      }
      assert(dut.io.accessFault.peek().litToBoolean,
        "TL denied response was not reported as a Ztt access fault")
      dut.io.reqValid.poke(false.B)
      dut.clock.step()
    }
  }
}
