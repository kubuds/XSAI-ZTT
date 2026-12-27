package xiangshan

import chisel3._
import chisel3.util._
import chiseltest._
import freechips.rocketchip.diplomacy.{AddressSet, BindingScope, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink.{TLBuffer, TLRAM}
import freechips.rocketchip.rocket.CSRs
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import system.SoCParamsKey
import xiangshan.backend.fu.{PMP, PMPChecker, ZttMemPort}
import xiangshan.cache.mmu.{TlbCmd, TlbRequestIO}
import xiangshan.mem.ZttMemEngine

class ZttPmpEngineScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  val engine = LazyModule(new ZttMemEngine(enableTranslation = true))
  val ram = LazyModule(new TLRAM(
    AddressSet(0x80000000L, 0xfff),
    cacheable = false,
    executable = false,
    beatBytes = 8
  ))
  ram.node := TLBuffer() := engine.node
  lazy val module = new ZttPmpEngineScopeModule(this)
}

class ZttPmpEngineScopeModule(outer: ZttPmpEngineScope) extends LazyModuleImp(outer) {
  val io = IO(new Bundle {
    val mem = Flipped(new ZttMemPort)
    val tlb = new TlbRequestIO(nRespDups = 2)
    val csrValid = Input(Bool())
    val csrAddr = Input(UInt(12.W))
    val csrData = Input(UInt(64.W))
  })
  val eng = outer.engine.module
  val _ = outer.ram.module
  val t = eng.tlb.get

  val pmp = Module(new PMP())
  pmp.io.distribute_csr.w.valid := io.csrValid
  pmp.io.distribute_csr.w.bits.addr := io.csrAddr
  pmp.io.distribute_csr.w.bits.data := io.csrData

  val checker = Module(new PMPChecker(lgMaxSize = 3, sameCycle = true))
  checker.io.check_env.keyIDen := false.B
  checker.io.check_env.cmode := false.B
  checker.io.check_env.mode := 3.U
  checker.io.check_env.debug := false.B
  checker.io.check_env.pmp := pmp.io.pmp
  checker.io.check_env.pma := pmp.io.pma

  checker.io.req.valid := t.resp.valid
  checker.io.req.bits.apply(t.resp.bits.paddr(0))

  eng.io.reqValid := io.mem.reqValid
  eng.io.reqWrite := io.mem.reqWrite
  eng.io.reqAddr := io.mem.reqAddr
  eng.io.reqWdata := io.mem.reqWdata
  eng.pmpFail := checker.io.resp.ld || checker.io.resp.st
  io.mem.reqReady := eng.io.reqReady
  io.mem.rdata := eng.io.rdata
  io.mem.reqPageFault := eng.io.reqPageFault
  io.mem.reqAccessFault := eng.io.reqAccessFault
  io.mem.reqGuestPageFault := eng.io.reqGuestPageFault

  io.tlb.req.valid := t.req.valid
  io.tlb.req.bits := t.req.bits
  t.req.ready := io.tlb.req.ready
  io.tlb.req_kill := t.req_kill
  t.resp.valid := io.tlb.resp.valid
  t.resp.bits := io.tlb.resp.bits
  io.tlb.resp.ready := t.resp.ready
}

class ZttPmpEngineTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ZttMemEngine" should "turn a PMP CSR-programmed denial into an access fault" in {
    val scope = LazyModule(new ZttPmpEngineScope()(p))
    test(scope.module) { dut =>
      dut.io.mem.reqValid.poke(false.B)
      dut.io.tlb.req.ready.poke(true.B)
      dut.io.tlb.resp.valid.poke(false.B)
      dut.io.tlb.resp.bits.paddr(0).poke(0.U)
      dut.io.csrValid.poke(false.B)

      // Program pmpcfg0/pmpaddr0 so entry 0 is a locked M-mode NAPOT deny.
      dut.io.csrAddr.poke(CSRs.pmpcfg0.U)
      dut.io.csrData.poke(0x18.U)
      dut.io.csrValid.poke(true.B)
      dut.clock.step()
      dut.io.csrAddr.poke(CSRs.pmpaddr0.U)
      dut.io.csrData.poke(((BigInt(1) << 46) - 1).U)
      dut.io.csrValid.poke(true.B)
      dut.clock.step()
      dut.io.csrAddr.poke(CSRs.pmpcfg0.U)
      dut.io.csrData.poke(0x98.U)
      dut.io.csrValid.poke(true.B)
      dut.clock.step()
      dut.io.csrValid.poke(false.B)
      dut.clock.step()

      dut.io.mem.reqValid.poke(true.B)
      dut.io.mem.reqWrite.poke(false.B)
      dut.io.mem.reqAddr.poke(0x1000.U)
      dut.io.mem.reqWdata.poke(0.U)
      var guard = 0
      while (dut.io.tlb.req.valid.peek().litValue == 0 && guard < 200) {
        dut.clock.step()
        guard += 1
      }
      assert(dut.io.tlb.req.valid.peek().litToBoolean, "engine did not issue a TLB request")
      dut.io.tlb.req.bits.vaddr.expect(0x1000.U)
      dut.io.tlb.req.bits.cmd.expect(TlbCmd.read)
      dut.clock.step()

      guard = 0
      while (dut.io.tlb.resp.ready.peek().litValue == 0 && guard < 200) {
        dut.clock.step()
        guard += 1
      }
      assert(dut.io.tlb.resp.ready.peek().litToBoolean, "engine did not wait for a TLB response")
      dut.io.tlb.resp.valid.poke(true.B)
      dut.io.tlb.resp.bits.paddr(0).poke(0x80000000L.U)
      dut.clock.step()
      dut.io.tlb.resp.valid.poke(false.B)

      assert(dut.io.mem.reqAccessFault.peek().litToBoolean,
        "real PMPChecker denial was not reported as a Ztt access fault")
      assert(!dut.io.mem.reqPageFault.peek().litToBoolean,
        "PMP denial was incorrectly reported as a page fault")
      dut.io.mem.reqValid.poke(false.B)
      dut.clock.step()
    }
  }
}
