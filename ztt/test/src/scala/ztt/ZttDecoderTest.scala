// Copyright (c) 2026 Futaba KUBUDS
//
// Tests for the full v0.6 instruction decoder.

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttDecoderTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttDecoder"

  "decoder" should "recognize all 138 v0.6 encodings" in {
    test(new ZttDecoder) { dut =>
      assert(ZttDecode.entries.size == 138)
      ZttDecode.entries.foreach { e =>
        val instr = e.value.toLong & 0xffffffffL
        dut.io.instr.poke(instr.U(32.W))
        dut.io.legal.expect(true.B)
        dut.io.op.expect(e.op.U(8.W))
        dut.io.fmt.expect(e.fmt.U(2.W))
      }
    }
  }

  it should "reject an unknown CUSTOM-1 operation" in {
    test(new ZttDecoder) { dut =>
      // opcode 0x7f is not allocated in v0.6.
      dut.io.instr.poke("h0000007f".U(32.W))
      dut.io.legal.expect(false.B)
    }
  }
}
