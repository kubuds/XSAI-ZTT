package xiangshan.backend.fu.wrapper

import chisel3._
import chisel3.util._

/** Small private scratch memory used only by Ztt FU verification tests. */
class ZttLocalMem(depth: Int = 1024) extends Module {
  val io = IO(new Bundle {
    val reqValid = Input(Bool())
    val reqReady = Output(Bool())
    val reqWrite = Input(Bool())
    val reqAddr = Input(UInt(64.W))
    val reqWdata = Input(UInt(32.W))
    val rdata = Output(UInt(32.W))
  })
  val mem = Mem(depth, UInt(32.W))
  val idx = io.reqAddr(11, 2)
  io.reqReady := true.B
  io.rdata := mem(idx)
  when(io.reqValid && io.reqWrite) {
    mem(idx) := io.reqWdata
  }
}
