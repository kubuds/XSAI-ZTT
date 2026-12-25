// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttPermTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec broadcast/shift"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, b: Seq[BigInt], scalar: Long): Unit = {
    dut.io.owned.poke(true.B)
    val sv = BigInt(scalar) & BigInt("ffffffffffffffff", 16)
    dut.io.rs1.poke(sv.U(64.W))
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(0.U(512.W))
    dut.io.mData1.poke(pack(b).U(512.W))
    dut.io.mData2.poke(0.U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String): BigInt = {
    val e = ZttDecode.byName(name)
    e.value | (BigInt(1) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)
  }

  "column/row broadcast" should "broadcast a selected column/row" in {
    test(new ZttExec) { dut =>
      val b = (0 until 16).map(i => BigInt(i + 1))
      setup(dut, b, 2)
      dut.io.instr.poke(instr("mcolbcast.ew.x").U)
      val colBcast = (0 until 16).map(i => b((i / 4) * 4 + 2))
      dut.io.mWriteData.expect(pack(colBcast).U(512.W))

      setup(dut, b, 1)
      dut.io.instr.poke(instr("mrowbcast.ew.x").U)
      val rowBcast = (0 until 16).map(i => b(1 * 4 + (i % 4)))
      dut.io.mWriteData.expect(pack(rowBcast).U(512.W))

      setup(dut, b, 4)
      dut.io.instr.poke(instr("mcolbcast.ew.x").U)
      dut.io.illegal.expect(true.B)
    }
  }

  "column/row shift" should "shift with zero fill and signed offsets" in {
    test(new ZttExec) { dut =>
      val b = (0 until 16).map(i => BigInt(i + 1))
      setup(dut, b, 1)
      dut.io.instr.poke(instr("mcolshift.ew.x").U)
      val colShift = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (c + 1 < 4) b(r * 4 + c + 1) else BigInt(0)
      }
      dut.io.mWriteData.expect(pack(colShift).U(512.W))

      setup(dut, b, -1L)
      dut.io.instr.poke(instr("mrowshift.ew.x").U)
      val rowShift = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (r - 1 >= 0) b((r - 1) * 4 + c) else BigInt(0)
      }
      dut.io.mWriteData.expect(pack(rowShift).U(512.W))
    }
  }
}
