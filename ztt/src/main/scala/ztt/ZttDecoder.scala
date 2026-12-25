// Copyright (c) 2026 Futaba KUBUDS
//
// XiangShan is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
//          http://license.coscl.org.cn/MulanPSL2
//
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND,
// EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT,
// MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.

package ztt

import chisel3._
import chisel3.util._

/** Full 138-entry Ztt v0.6 instruction decoder.
  *
  * The decoder maps the raw 32-bit instruction to a stable opcode id and
  * reports the R3/R2/R1 format.  Field extraction is deliberately left to
  * the execution engine: the v0.6 field names differ by format and by
  * instruction family, while the fixed-bit mask is the stable contract.
  */
class ZttDecoder extends Module {
  val io = IO(new Bundle {
    val instr = Input(UInt(32.W))
    val legal = Output(Bool())
    val op = Output(UInt(8.W))
    val fmt = Output(UInt(2.W))
  })

  val legal = WireInit(false.B)
  val op = WireInit(0.U(8.W))
  val fmt = WireInit(0.U(2.W))

  ZttDecode.entries.foreach { e =>
    when((io.instr & e.mask.U(32.W)) === e.value.U(32.W)) {
      legal := true.B
      op := e.op.U(8.W)
      fmt := e.fmt.U(2.W)
    }
  }

  io.legal := legal
  io.op := op
  io.fmt := fmt
}
