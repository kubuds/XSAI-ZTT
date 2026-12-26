package xiangshan

import chisel3._
import chiseltest._
import freechips.rocketchip.diplomacy.{AddressSet, BindingScope, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink.TLRAM
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.mem.ZttMemEngine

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
  eng.io.reqValid := io.reqValid
  eng.io.reqWrite := io.reqWrite
  eng.io.reqAddr := io.reqAddr
  eng.io.reqWdata := io.reqWdata
  io.reqReady := eng.io.reqReady
  io.rdata := eng.io.rdata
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
}
