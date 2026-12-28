package xiangshan.mem

import org.chipsalliance.cde.config.Parameters
import chisel3._
import chisel3.util._
import freechips.rocketchip.diplomacy.{IdRange, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink._
import xiangshan.backend.fu.ZttMemPort
import xiangshan.cache.mmu.{TlbCmd, TlbRequestIO}
import xscache.coupledL2.{MemBackTypeMM, MemBackTypeMMField, MemPageTypeNC, MemPageTypeNCField}

/** Interim single-beat Ztt memory endpoint.
  *
  * It turns the Ztt FU's valid/ready element protocol into one TL-UL
  * Get/PutPartial per element on the uncached L2 port.  Translation can be
  * enabled with a TlbRequestIO port; the default build keeps using the
  * programmer-provided physical address.  TLB page/access faults and TL
  * denied/corrupt responses are reported through the memory port; PMP checks,
  * ordering and replay are still to be added before this is a production LSU
  * path.
  */
class ZttMemEngine(val enableTranslation: Boolean = false)(implicit p: Parameters) extends LazyModule {
  val node = TLClientNode(Seq(TLMasterPortParameters.v1(
    clients = Seq(TLMasterParameters.v1(
      "ztt-mem",
      sourceId = IdRange(0, 1)
    )),
    requestFields = Seq(MemBackTypeMMField(), MemPageTypeNCField())
  )))

  lazy val module = new ZttMemEngineImp(this)
}

class ZttMemEngineImp(outer: ZttMemEngine) extends LazyModuleImp(outer) {
  val io = IO(Flipped(new ZttMemPort))
  val pmpFail = IO(Input(Bool()))
  val tlb = if (outer.enableTranslation) Some(IO(new TlbRequestIO(nRespDups = 2))) else None

  val (bus, edge) = outer.node.out.head
  val dataBits = bus.a.bits.data.getWidth
  val offsetBits = log2Ceil(dataBits / 8)

  val idle :: tlbReq :: tlbResp :: send :: waitResponse :: respond :: Nil = Enum(6)
  val state = RegInit(idle)
  val addrReg = Reg(UInt(64.W))
  val vaReg = Reg(UInt(64.W))
  val writeReg = Reg(Bool())
  val wdataReg = Reg(UInt(32.W))
  val offsetReg = Reg(UInt(offsetBits.W))
  val rdataReg = Reg(UInt(32.W))
  val pageFaultReg = RegInit(false.B)
  val accessFaultReg = RegInit(false.B)
  val guestPageFaultReg = RegInit(false.B)

  val mask = edge.mask(addrReg, 2.U)
  val getA = edge.Get(0.U, addrReg, 2.U)._2
  val putA = edge.Put(
    0.U,
    addrReg,
    2.U,
    wdataReg.pad(dataBits) << (offsetReg * 8.U),
    mask
  )._2

  bus.a.valid := state === send
  bus.a.bits := Mux(writeReg, putA, getA)
  bus.a.bits.user.lift(MemBackTypeMM).foreach(_ := false.B)
  bus.a.bits.user.lift(MemPageTypeNC).foreach(_ := true.B)
  bus.b.ready := false.B
  bus.c.valid := false.B
  bus.c.bits := DontCare
  bus.d.ready := state === waitResponse
  bus.e.valid := false.B
  bus.e.bits := DontCare

  io.reqReady := state === respond
  io.rdata := rdataReg
  io.reqPageFault := pageFaultReg
  io.reqAccessFault := accessFaultReg
  io.reqGuestPageFault := guestPageFaultReg

  val responseData = (bus.d.bits.data >> (offsetReg * 8.U))(31, 0)

  if (outer.enableTranslation) {
    val t = tlb.get
    t.req.valid := state === tlbReq
    t.req.bits.vaddr := vaReg(t.req.bits.vaddr.getWidth - 1, 0)
    t.req.bits.fullva := vaReg
    t.req.bits.checkfullva := false.B
    t.req.bits.cmd := Mux(writeReg, TlbCmd.write, TlbCmd.read)
    t.req.bits.hyperinst := false.B
    t.req.bits.hlvx := false.B
    t.req.bits.size := 2.U
    t.req.bits.kill := false.B
    t.req.bits.memidx := 0.U.asTypeOf(t.req.bits.memidx)
    t.req.bits.fromHwPrefetch := false.B
    t.req.bits.no_translate := false.B
    t.req.bits.pmp_addr := 0.U
    t.req.bits.frm_mabuf := false.B
    t.req.bits.debug.pc := 0.U
    t.req.bits.debug.robIdx := 0.U.asTypeOf(t.req.bits.debug.robIdx)
    t.req.bits.debug.isFirstIssue := false.B
    t.req_kill := false.B
    // TLBNonBlock requires non-block requestors to keep resp.ready high even
    // when no request is outstanding.  The engine consumes the response only
    // in tlbResp.
    t.resp.ready := true.B
  }

  switch(state) {
    is(idle) {
      when(io.reqValid) {
        vaReg := io.reqAddr
        addrReg := io.reqAddr
        writeReg := io.reqWrite
        wdataReg := io.reqWdata
        offsetReg := io.reqAddr(offsetBits - 1, 0)
        pageFaultReg := false.B
        accessFaultReg := false.B
        guestPageFaultReg := false.B
        if (outer.enableTranslation) {
          state := tlbReq
        } else {
          state := send
        }
      }
    }
    is(tlbReq) {
      if (outer.enableTranslation) {
        when(tlb.get.req.ready) {
          state := tlbResp
        }
      }
    }
    is(tlbResp) {
      if (outer.enableTranslation) {
        val t = tlb.get
        val pf = t.resp.bits.excp(0).pf.ld || t.resp.bits.excp(0).pf.st
        val gpf = t.resp.bits.excp(0).gpf.ld || t.resp.bits.excp(0).gpf.st
        val af = t.resp.bits.excp(0).af.ld || t.resp.bits.excp(0).af.st
        when(t.resp.valid) {
          when(af || pmpFail) {
            accessFaultReg := true.B
            state := respond
          }.elsewhen(gpf) {
            guestPageFaultReg := true.B
            state := respond
          }.elsewhen(pf) {
            pageFaultReg := true.B
            state := respond
          }.otherwise {
            addrReg := t.resp.bits.paddr(0)
            state := send
          }
        }
      }
    }
    is(send) {
      when(bus.a.ready) {
        state := waitResponse
      }
    }
    is(waitResponse) {
      when(bus.d.valid) {
        when(bus.d.bits.denied || bus.d.bits.corrupt) {
          accessFaultReg := true.B
          state := respond
        }.otherwise {
          rdataReg := responseData
          state := respond
        }
      }
    }
    is(respond) {
      state := idle
    }
  }
}
