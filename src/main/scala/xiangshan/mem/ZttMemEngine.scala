package xiangshan.mem

import org.chipsalliance.cde.config.Parameters
import chisel3._
import chisel3.util._
import freechips.rocketchip.diplomacy.{IdRange, LazyModule, LazyModuleImp}
import freechips.rocketchip.tilelink._
import xiangshan.backend.fu.ZttMemPort
import xscache.coupledL2.{MemBackTypeMM, MemBackTypeMMField, MemPageTypeNC, MemPageTypeNCField}

/** Interim single-beat Ztt memory endpoint.
  *
  * It turns the Ztt FU's valid/ready element protocol into one TL-UL
  * Get/PutPartial per element on the uncached L2 port.  The current path uses
  * the physical address directly; TLB translation, access faults and ordering
  * are still to be added before this is a production LSU path.
  */
class ZttMemEngine()(implicit p: Parameters) extends LazyModule {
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

  val (bus, edge) = outer.node.out.head
  val dataBits = bus.a.bits.data.getWidth
  val offsetBits = log2Ceil(dataBits / 8)

  val idle :: send :: waitResponse :: respond :: Nil = Enum(4)
  val state = RegInit(idle)
  val addrReg = Reg(UInt(64.W))
  val writeReg = Reg(Bool())
  val wdataReg = Reg(UInt(32.W))
  val offsetReg = Reg(UInt(offsetBits.W))
  val rdataReg = Reg(UInt(32.W))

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

  val responseData = (bus.d.bits.data >> (offsetReg * 8.U))(31, 0)

  switch(state) {
    is(idle) {
      when(io.reqValid) {
        addrReg := io.reqAddr
        writeReg := io.reqWrite
        wdataReg := io.reqWdata
        offsetReg := io.reqAddr(offsetBits - 1, 0)
        state := send
      }
    }
    is(send) {
      when(bus.a.ready) {
        state := waitResponse
      }
    }
    is(waitResponse) {
      when(bus.d.valid) {
        rdataReg := responseData
        state := respond
      }
    }
    is(respond) {
      state := idle
    }
  }
}
