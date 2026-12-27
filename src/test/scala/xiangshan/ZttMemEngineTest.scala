package xiangshan

import chisel3._
import chiseltest._
import freechips.rocketchip.diplomacy.{AddressSet, BindingScope, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink.{TLBuffer, TLRAM, TLXbar}
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.mem.ZttMemEngine
import xiangshan.backend.fu.ZttMemPort

class ZttMemEngineScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  val engine = LazyModule(new ZttMemEngine())
  val ram = LazyModule(new TLRAM(
    AddressSet(0x80000000L, 0xfff),
    cacheable = false,
    executable = false,
    beatBytes = 8
  ))
  ram.node := engine.node

  lazy val module = new ZttMemEngineScopeModule(this)
}

class ZttMemEngineScopeModule(outer: ZttMemEngineScope) extends LazyModuleImp(outer) {
  val io = IO(new Bundle {
    val reqValid = Input(Bool())
    val reqReady = Output(Bool())
    val reqWrite = Input(Bool())
    val reqAddr = Input(UInt(64.W))
    val reqWdata = Input(UInt(32.W))
    val rdata = Output(UInt(32.W))
  })
  val eng = outer.engine.module
  val _ = outer.ram.module
  eng.pmpFail := false.B
  eng.io.reqValid := io.reqValid
  eng.io.reqWrite := io.reqWrite
  eng.io.reqAddr := io.reqAddr
  eng.io.reqWdata := io.reqWdata
  io.reqReady := eng.io.reqReady
  io.rdata := eng.io.rdata
}

class ZttMemEngineXbarScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  val xbar = TLXbar()
  val engine0 = LazyModule(new ZttMemEngine())
  val engine1 = LazyModule(new ZttMemEngine())
  val ram = LazyModule(new TLRAM(
    AddressSet(0x80000000L, 0xfff),
    cacheable = false,
    executable = false,
    beatBytes = 8
  ))
  xbar := TLBuffer() := engine0.node
  xbar := TLBuffer() := engine1.node
  ram.node := xbar

  lazy val module = new ZttMemEngineXbarScopeModule(this)
}

class ZttMemEngineXbarScopeModule(outer: ZttMemEngineXbarScope) extends LazyModuleImp(outer) {
  val io = IO(new Bundle {
    val port0 = Flipped(new ZttMemPort)
    val port1 = Flipped(new ZttMemPort)
  })
  val eng0 = outer.engine0.module
  val eng1 = outer.engine1.module
  val _ = outer.ram.module
  eng0.pmpFail := false.B
  eng1.pmpFail := false.B
  eng0.io.reqValid := io.port0.reqValid
  eng0.io.reqWrite := io.port0.reqWrite
  eng0.io.reqAddr := io.port0.reqAddr
  eng0.io.reqWdata := io.port0.reqWdata
  io.port0.reqReady := eng0.io.reqReady
  io.port0.rdata := eng0.io.rdata
  io.port0.reqPageFault := eng0.io.reqPageFault
  io.port0.reqAccessFault := eng0.io.reqAccessFault
  io.port0.reqGuestPageFault := eng0.io.reqGuestPageFault
  eng1.io.reqValid := io.port1.reqValid
  eng1.io.reqWrite := io.port1.reqWrite
  eng1.io.reqAddr := io.port1.reqAddr
  eng1.io.reqWdata := io.port1.reqWdata
  io.port1.reqReady := eng1.io.reqReady
  io.port1.rdata := eng1.io.rdata
  io.port1.reqPageFault := eng1.io.reqPageFault
  io.port1.reqAccessFault := eng1.io.reqAccessFault
  io.port1.reqGuestPageFault := eng1.io.reqGuestPageFault
}

class ZttMemEngineTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ZttMemEngine" should "write and read 32-bit words through TileLink" in {
    val scope = LazyModule(new ZttMemEngineScope()(p))
    test(scope.module) { dut =>
      dut.io.reqValid.poke(false.B)
      dut.io.reqWrite.poke(false.B)
      dut.io.reqAddr.poke(0.U)
      dut.io.reqWdata.poke(0.U)

      def write(addr: BigInt, data: BigInt): Unit = {
        dut.io.reqValid.poke(true.B)
        dut.io.reqWrite.poke(true.B)
        dut.io.reqAddr.poke(addr.U)
        dut.io.reqWdata.poke(data.U)
        while (!dut.io.reqReady.peek().litToBoolean) {
          dut.clock.step()
        }
        dut.clock.step()
        dut.io.reqValid.poke(false.B)
      }

      def read(addr: BigInt): BigInt = {
        dut.io.reqValid.poke(true.B)
        dut.io.reqWrite.poke(false.B)
        dut.io.reqAddr.poke(addr.U)
        while (!dut.io.reqReady.peek().litToBoolean) {
          dut.clock.step()
        }
        val data = dut.io.rdata.peek().litValue
        dut.clock.step()
        dut.io.reqValid.poke(false.B)
        data
      }

      write(0x80000000L, BigInt("11223344", 16))
      write(0x80000004L, BigInt("55667788", 16))
      assert(read(0x80000000L) == BigInt("11223344", 16))
      assert(read(0x80000004L) == BigInt("55667788", 16))
    }
  }

  "ZttMemEngine" should "share a TLXbar with another client" in {
    val scope = LazyModule(new ZttMemEngineXbarScope()(p))
    test(scope.module) { dut =>
      dut.io.port0.reqValid.poke(false.B)
      dut.io.port0.reqWrite.poke(false.B)
      dut.io.port0.reqAddr.poke(0.U)
      dut.io.port0.reqWdata.poke(0.U)
      dut.io.port1.reqValid.poke(false.B)
      dut.io.port1.reqWrite.poke(false.B)
      dut.io.port1.reqAddr.poke(0.U)
      dut.io.port1.reqWdata.poke(0.U)

      dut.io.port0.reqValid.poke(true.B)
      dut.io.port0.reqWrite.poke(true.B)
      dut.io.port0.reqAddr.poke(0x80000000L.U)
      dut.io.port0.reqWdata.poke(BigInt("deadbeef", 16).U)
      while (!dut.io.port0.reqReady.peek().litToBoolean) { dut.clock.step() }
      dut.clock.step()
      dut.io.port0.reqValid.poke(false.B)

      dut.io.port1.reqValid.poke(true.B)
      dut.io.port1.reqWrite.poke(false.B)
      dut.io.port1.reqAddr.poke(0x80000000L.U)
      while (!dut.io.port1.reqReady.peek().litToBoolean) { dut.clock.step() }
      assert(dut.io.port1.rdata.peek().litValue == BigInt("deadbeef", 16))
      dut.clock.step()
      dut.io.port1.reqValid.poke(false.B)
    }
  }
}
