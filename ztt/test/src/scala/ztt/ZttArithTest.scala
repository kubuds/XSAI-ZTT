// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttArithTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec integer arithmetic"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, a: Seq[BigInt], b: Seq[BigInt], d: Seq[BigInt], scalar: BigInt = 0): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(scalar.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(a).U(512.W))
    dut.io.mData1.poke(pack(b).U(512.W))
    dut.io.mData2.poke(pack(d).U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String, ms2: Int, ms1: Int, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(ms2) << 20) | (BigInt(ms1) << 15) | (BigInt(md) << 7)

  private def signed(x: BigInt): BigInt = if (x.testBit(31)) x - (BigInt(1) << 32) else x
  private def u32(x: BigInt): BigInt = x & BigInt("ffffffff", 16)

  "mabs and mabsdiff" should "compute absolute values" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => u32(BigInt(i - 8)))
      setup(dut, a, Seq.fill(16)(0), Seq.fill(16)(0))
      dut.io.instr.poke(instr("mabs.ew", 0, 0, 2).U)
      dut.io.mWriteData.expect(pack(a.map(x => (signed(x).abs))).U(512.W))
      val b = (0 until 16).map(i => BigInt(3 + i))
      val c = (0 until 16).map(i => BigInt(10 + i))
      setup(dut, c, b, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mabsdiff.ew", 1, 0, 2).U)
      dut.io.mWriteData.expect(pack(c.zip(b).map { case (x, y) => (x - y).abs }).U(512.W))
    }
  }

  "mmean and mhdiff" should "use the destination rounding mode" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(3 + i))
      val b = (0 until 16).map(i => BigInt(4 + i))
      setup(dut, a, b, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mmean.ew", 1, 0, 2).U)
      // RNE of (7+2i)/2 for 3/4, 4/5, ...; first two: 3.5->4, 4.5->4
      val expMean = a.zip(b).map { case (x, y) =>
        val s = x + y
        if ((s & 1) == 1) (s >> 1) + (if ((s & 3) == 3) 1 else 0) else s >> 1
      }
      dut.io.mWriteData.expect(pack(expMean).U(512.W))
      dut.io.instr.poke(instr("mmax.ew", 1, 0, 2).U)
      dut.io.mWriteData.expect(pack(a.zip(b).map { case (x, y) => x.max(y) }).U(512.W))
    }
  }

  "mmulacc and mmuladd" should "use the pre-instruction destination" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i + 1))
      val b = (0 until 16).map(i => BigInt(2))
      val d = (0 until 16).map(i => BigInt(100 + i))
      setup(dut, a, b, d)
      dut.io.instr.poke(instr("mmulacc.ew", 1, 0, 2).U)
      dut.io.mWriteData.expect(pack(a.zip(b).zip(d).map { case ((x, y), z) => u32(z + x * y) }).U(512.W))
      dut.io.instr.poke(instr("mmuladd.ew", 1, 0, 2).U)
      dut.io.mWriteData.expect(pack(a.zip(b).zip(d).map { case ((x, y), z) => u32(x + y * z) }).U(512.W))
    }
  }

  "scalar arithmetic" should "use the amestype scalar and ms2" in {
    test(new ZttExec) { dut =>
      val b = (0 until 16).map(i => BigInt(i + 1))
      setup(dut, Seq.fill(16)(0), b, Seq.fill(16)(0), 5)
      dut.io.instr.poke(instr("mmax.ew.x", 1, 0, 2).U)
      dut.io.mWriteData.expect(pack(b.map(x => x.max(BigInt(5)))).U(512.W))
      dut.io.instr.poke(instr("mmul.ew.x", 1, 0, 2).U)
      dut.io.mWriteData.expect(pack(b.map(x => u32(x * 5))).U(512.W))
    }
  }
}
