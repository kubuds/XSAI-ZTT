// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

/** Interim cycle characterization for the standalone memory unit.
  *
  * This is not an end-to-end XSAI benchmark: it measures the exact number of
  * cycles the current ZttMem prototype needs for one 4x4 int32 transfer with
  * an always-ready, zero-latency request port.
  */
class ZttPerfTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttMem performance"

  "mls.rm" should "take one cycle per element plus setup" in {
    test(new ZttMem) { dut =>
      dut.io.memReqReady.poke(true.B)
      dut.io.owned.poke(true.B)
      dut.io.mdType.poke(ZttType.int32.U)
      dut.io.instr.poke((ZttDecode.byName("mls.rm").value | (BigInt(0) << 7)).U)
      dut.io.rs1.poke(0x100.U)
      dut.io.rs2.poke(0.U)
      dut.io.mData.poke(0.U(512.W))
      dut.io.memRdata.poke(0.U(32.W))
      dut.io.start.poke(true.B)
      dut.clock.step()
      dut.io.start.poke(false.B)

      var cycles = 1
      var guard = 0
      while (dut.io.done.peek().litValue == 0 && guard < 100) {
        assert(dut.io.memReqValid.peek().litValue == 1)
        dut.clock.step()
        cycles += 1
        guard += 1
      }
      assert(cycles == 17)
      assert(guard == 16)
    }
  }
}
