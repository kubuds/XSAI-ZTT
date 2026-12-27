package xiangshan

import chisel3._
import chiseltest._
import freechips.rocketchip.diplomacy.{AddressSet, BindingScope, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink.{TLBuffer, TLRAM}
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.fu.ZttMemPort
import xiangshan.cache.mmu.{TlbCmd, TlbRequestIO}
import xiangshan.mem.ZttMemEngine

class ZttMemEngineTlbScope()(implicit p: Parameters) extends LazyModule with BindingScope {
  val engine = LazyModule(new ZttMemEngine(enableTranslation = true))
  val ram = LazyModule(new TLRAM(
    AddressSet(0x80000000L, 0xfff),
    cacheable = false,
    executable = false,
    beatBytes = 8
  ))
  ram.node := TLBuffer() := engine.node
  lazy val module = new ZttMemEngineTlbScopeModule(this)
}

class ZttMemEngineTlbScopeModule(outer: ZttMemEngineTlbScope) extends LazyModuleImp(outer) {
  val io = IO(new Bundle {
    val mem = Flipped(new ZttMemPort)
    val tlb = new TlbRequestIO(nRespDups = 2)
    val pmpFail = Input(Bool())
  })
  val eng = outer.engine.module
  val _ = outer.ram.module
  val t = eng.tlb.get
  eng.io.reqValid := io.mem.reqValid
  eng.io.reqWrite := io.mem.reqWrite
  eng.io.reqAddr := io.mem.reqAddr
  eng.io.reqWdata := io.mem.reqWdata
  eng.pmpFail := io.pmpFail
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

class ZttMemEngineTlbTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ZttMemEngine" should "translate a virtual address through its TLB port" in {
    val scope = LazyModule(new ZttMemEngineTlbScope()(p))
    test(scope.module) { dut =>
      dut.io.mem.reqValid.poke(false.B)
      dut.io.pmpFail.poke(false.B)
      dut.io.tlb.req.ready.poke(true.B)
      dut.io.tlb.resp.valid.poke(false.B)
      dut.io.tlb.resp.bits.paddr(0).poke(0.U)

      def issue(write: Boolean, va: BigInt, wdata: BigInt, cmd: UInt): (BigInt, Int) = {
        var cycles = 0
        dut.io.mem.reqValid.poke(true.B)
        dut.io.mem.reqWrite.poke(write.B)
        dut.io.mem.reqAddr.poke(va.U)
        dut.io.mem.reqWdata.poke(wdata.U)
        var guard = 0
        while (dut.io.tlb.req.valid.peek().litValue == 0 && guard < 200) {
          dut.clock.step()
          guard += 1
          cycles += 1
        }
        assert(dut.io.tlb.req.valid.peek().litToBoolean, "engine did not issue a TLB request")
        dut.io.tlb.req.bits.vaddr.expect(va.U)
        dut.io.tlb.req.bits.cmd.expect(cmd)
        dut.clock.step()
        cycles += 1
        guard = 0
        while (dut.io.tlb.resp.ready.peek().litValue == 0 && guard < 200) {
          dut.clock.step()
          guard += 1
          cycles += 1
        }
        assert(dut.io.tlb.resp.ready.peek().litToBoolean, "engine did not wait for a TLB response")
        dut.io.tlb.resp.valid.poke(true.B)
        dut.io.tlb.resp.bits.paddr(0).poke(0x80000000L.U)
        dut.clock.step()
        cycles += 1
        dut.io.tlb.resp.valid.poke(false.B)
        guard = 0
        while (dut.io.mem.reqReady.peek().litValue == 0 && guard < 500) {
          dut.clock.step()
          guard += 1
          cycles += 1
        }
        assert(dut.io.mem.reqReady.peek().litToBoolean, "memory request did not complete")
        val data = dut.io.mem.rdata.peek().litValue
        dut.io.mem.reqValid.poke(false.B)
        dut.clock.step()
        (data, cycles)
      }

      val (_, writeCycles) = issue(write = true, va = 0x1000, wdata = BigInt("12345678", 16), cmd = TlbCmd.write)
      val (got, readCycles) = issue(write = false, va = 0x1000, wdata = 0, cmd = TlbCmd.read)
      println(s"[ztt-tlb-bench] write=$writeCycles read=$readCycles")
      assert(got == BigInt("12345678", 16), s"translated read got=${got.toString(16)}")
    }
  }
  "ZttMemEngine" should "report TLB page and access faults" in {
    val scope = LazyModule(new ZttMemEngineTlbScope()(p))
    test(scope.module) { dut =>
      dut.io.mem.reqValid.poke(false.B)
      dut.io.pmpFail.poke(false.B)
      dut.io.tlb.req.ready.poke(true.B)
      dut.io.tlb.resp.valid.poke(false.B)
      dut.io.tlb.resp.bits.paddr(0).poke(0.U)
      dut.io.tlb.resp.bits.excp(0).pf.ld.poke(false.B)
      dut.io.tlb.resp.bits.excp(0).pf.st.poke(false.B)
      dut.io.tlb.resp.bits.excp(0).af.ld.poke(false.B)
      dut.io.tlb.resp.bits.excp(0).af.st.poke(false.B)
      dut.io.tlb.resp.bits.excp(0).gpf.ld.poke(false.B)
      dut.io.tlb.resp.bits.excp(0).gpf.st.poke(false.B)

      def issueFault(write: Boolean, va: BigInt, cmd: UInt, pf: Boolean, af: Boolean, pmp: Boolean = false, gpf: Boolean = false): (Boolean, Boolean, Boolean) = {
        dut.io.mem.reqValid.poke(true.B)
        dut.io.mem.reqWrite.poke(write.B)
        dut.io.mem.reqAddr.poke(va.U)
        dut.io.mem.reqWdata.poke(0.U)
        var guard = 0
        while (dut.io.tlb.req.valid.peek().litValue == 0 && guard < 200) {
          dut.clock.step()
          guard += 1
        }
        assert(dut.io.tlb.req.valid.peek().litToBoolean, "engine did not issue a TLB request")
        dut.io.tlb.req.bits.cmd.expect(cmd)
        dut.clock.step()
        guard = 0
        while (dut.io.tlb.resp.ready.peek().litValue == 0 && guard < 200) {
          dut.clock.step()
          guard += 1
        }
        dut.io.tlb.resp.valid.poke(true.B)
        dut.io.tlb.resp.bits.paddr(0).poke(0x80000000L.U)
        dut.io.tlb.resp.bits.excp(0).pf.ld.poke(pf.B)
        dut.io.tlb.resp.bits.excp(0).pf.st.poke(false.B)
        dut.io.tlb.resp.bits.excp(0).af.ld.poke(false.B)
        dut.io.tlb.resp.bits.excp(0).af.st.poke(af.B)
        dut.io.tlb.resp.bits.excp(0).gpf.ld.poke(gpf.B)
        dut.io.tlb.resp.bits.excp(0).gpf.st.poke(false.B)
        dut.io.pmpFail.poke(pmp.B)
        dut.clock.step()
        dut.io.tlb.resp.valid.poke(false.B)
        guard = 0
        while (dut.io.mem.reqReady.peek().litValue == 0 && guard < 500) {
          dut.clock.step()
          guard += 1
        }
        assert(dut.io.mem.reqReady.peek().litToBoolean, "faulted memory request did not complete")
        val page = dut.io.mem.reqPageFault.peek().litToBoolean
        val access = dut.io.mem.reqAccessFault.peek().litToBoolean
        val guest = dut.io.mem.reqGuestPageFault.peek().litToBoolean
        dut.io.mem.reqValid.poke(false.B)
        dut.io.pmpFail.poke(false.B)
        dut.clock.step()
        (page, access, guest)
      }

      val (pf, af, gf) = issueFault(write = false, va = 0x1000, cmd = TlbCmd.read, pf = true, af = false)
      assert(pf && !af && !gf, s"expected page fault, got page=$pf access=$af guest=$gf")
      val (pf2, af2, gf2) = issueFault(write = true, va = 0x1000, cmd = TlbCmd.write, pf = false, af = true)
      assert(!pf2 && af2 && !gf2, s"expected access fault, got page=$pf2 access=$af2 guest=$gf2")
      val (pf3, af3, gf3) = issueFault(write = false, va = 0x1000, cmd = TlbCmd.read, pf = false, af = false, pmp = true)
      assert(!pf3 && af3 && !gf3, s"expected PMP access fault, got page=$pf3 access=$af3 guest=$gf3")
      val (pf4, af4, gf4) = issueFault(write = false, va = 0x1000, cmd = TlbCmd.read, pf = false, af = false, gpf = true)
      assert(!pf4 && !af4 && gf4, s"expected guest page fault, got page=$pf4 access=$af4 guest=$gf4")
      val (pf5, af5, gf5) = issueFault(write = true, va = 0x1000, cmd = TlbCmd.write, pf = true, af = false)
      assert(pf5 && !af5 && !gf5, s"expected store page fault, got page=$pf5 access=$af5 guest=$gf5")
      val (pf6, af6, gf6) = issueFault(write = true, va = 0x1000, cmd = TlbCmd.write, pf = false, af = false, gpf = true)
      assert(!pf6 && !af6 && gf6, s"expected store guest page fault, got page=$pf6 access=$af6 guest=$gf6")
    }
  }

}
