// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttExecTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec"

  private def op3(funct7: Int, ms2: Int, rs1: Int, md: Int): BigInt =
    (BigInt(funct7) << 25) | (BigInt(ms2) << 20) | (BigInt(rs1) << 15) |
      (BigInt(md) << 7) | BigInt(0x2b)

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt(0xffffffffL)) << (32 * i) }.sum

  private def unpack(x: BigInt): Seq[BigInt] =
    (0 until 16).map(i => (x >> (32 * i)) & BigInt(0xffffffffL))

  private def setup(dut: ZttExec, a: Seq[BigInt], b: Seq[BigInt], scalar: BigInt, amestype: BigInt = ZttType.int32): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(scalar.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(a).U(512.W))
    dut.io.mData1.poke(pack(b).U(512.W))
    dut.io.mData2.poke(0.U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(amestype.U)
  }

  "madd.ew" should "add elementwise and return one destination write" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i))
      val b = (0 until 16).map(i => BigInt(100 + i))
      setup(dut, a, b, 0)
      dut.io.instr.poke(op3(0x02, 1, 0, 2).U)
      dut.io.mWriteEn.expect(true.B)
      dut.io.mWriteAddr.expect(2.U)
      dut.io.mUnSet.expect(false.B)
      dut.io.illegal.expect(false.B)
      dut.io.mWriteData.expect(pack(a.zip(b).map { case (x, y) => (x + y) & BigInt(0xffffffffL) }).U(512.W))
    }
  }

  "scalar madd.ew.x" should "broadcast the scalar from rs1" in {
    test(new ZttExec) { dut =>
      val b = (0 until 16).map(i => BigInt(i * 3))
      setup(dut, Seq.fill(16)(0), b, 7)
      dut.io.instr.poke(op3(0x03, 1, 5, 2).U)
      dut.io.mWriteEn.expect(true.B)
      dut.io.mWriteData.expect(pack(b.map(x => (x + 7) & BigInt(0xffffffffL))).U(512.W))
    }
  }

  "msub" should "subtract ms1 from ms2" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i + 1))
      val b = (0 until 16).map(i => BigInt(100 - i))
      setup(dut, a, b, 0)
      dut.io.instr.poke(op3(0x18, 1, 0, 2).U)
      dut.io.mWriteData.expect(pack(b.zip(a).map { case (x, y) => (x - y) & BigInt(0xffffffffL) }).U(512.W))
    }
  }

  "mmulacc.2d" should "accumulate a 4x4 int32 product into Acc" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i % 4 + 1))
      val b = (0 until 16).map(i => BigInt(i / 4 + 1))
      val c = (0 until 16).map(i => BigInt(i))
      val e = ZttDecode.byName("mmulacc.2d")
      val instr = e.value | (BigInt(1) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)
      setup(dut, a, b, 0)
      dut.io.accData.poke(pack(c).U(512.W))
      dut.io.instr.poke(instr.U)
      dut.io.accWen.expect(true.B)
      dut.io.mWriteEn.expect(false.B)
      val expected = (0 until 4).flatMap { i =>
        (0 until 4).map { j =>
          val s = (0 until 4).map(q => a(i * 4 + q) * b(q * 4 + j)).sum
          (c(i * 4 + j) + s) & BigInt(0xffffffffL)
        }
      }
      dut.io.accWriteData.expect(pack(expected).U(512.W))
    }
  }

  "bitwise and shift instructions" should "operate on int32 elements" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(0x80000000L) | BigInt(i))
      val b = (0 until 16).map(i => BigInt(i % 8))
      setup(dut, a, b, 0)
      val andE = ZttDecode.byName("mand.ew")
      dut.io.instr.poke((andE.value | (BigInt(1) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      dut.io.mWriteData.expect(pack(a.zip(b).map { case (x, y) => x & y }).U(512.W))

      val sllE = ZttDecode.byName("msll.ew")
      dut.io.instr.poke((sllE.value | (BigInt(1) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      dut.io.mWriteData.expect(pack(a.zip(b).map { case (x, y) => (x << y.toInt) & BigInt(0xffffffffL) }).U(512.W))

      val sraE = ZttDecode.byName("msra.ew")
      dut.io.instr.poke((sraE.value | (BigInt(1) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      def sra(x: BigInt, n: Int): BigInt = {
        val signed = if (x.testBit(31)) x - (BigInt(1) << 32) else x
        (signed >> n) & BigInt(0xffffffffL)
      }
      dut.io.mWriteData.expect(pack(a.zip(b).map { case (x, y) => sra(x, y.toInt) }).U(512.W))
    }
  }

  "FP32 tuple" should "set UN and not write" in {
    test(new ZttExec) { dut =>
      val a = Seq.fill(16)(BigInt(1))
      val b = Seq.fill(16)(BigInt(2))
      setup(dut, a, b, 0, ZttType.fp32)
      dut.io.md0.poke(ZttType.fp32.U)
      dut.io.instr.poke(op3(0x02, 1, 0, 2).U)
      dut.io.mWriteEn.expect(false.B)
      dut.io.mUnSet.expect(true.B)
      dut.io.illegal.expect(false.B)
    }
  }
}

class ZttCompareTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec compare/predication"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, a: Seq[BigInt], b: Seq[BigInt], d: Seq[BigInt], amestype: BigInt = ZttType.int32): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(0.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(a).U(512.W))
    dut.io.mData1.poke(pack(b).U(512.W))
    dut.io.mData2.poke(pack(d).U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(amestype.U)
  }

  private def instr(name: String, ms2: Int, ms1: Int, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(ms2) << 20) | (BigInt(ms1) << 15) | (BigInt(md) << 7)

  private def signed(x: BigInt): BigInt = if (x.testBit(31)) x - (BigInt(1) << 32) else x

  "mcmpge.ew" should "produce all-ones or zero based on signed comparison" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i - 8))
      val b = (0 until 16).map(i => BigInt(0))
      setup(dut, a, b, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mcmpge.ew", 1, 0, 2).U)
      val exp = a.map(x => if (signed(x) >= 0) BigInt("ffffffff", 16) else BigInt(0))
      dut.io.mWriteData.expect(pack(exp).U(512.W))
    }
  }

  "mcmplt.ew" should "produce a mask for less-than" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i - 8))
      val b = (0 until 16).map(i => BigInt(0))
      setup(dut, a, b, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mcmplt.ew", 1, 0, 2).U)
      val exp = a.map(x => if (signed(x) < 0) BigInt("ffffffff", 16) else BigInt(0))
      dut.io.mWriteData.expect(pack(exp).U(512.W))
    }
  }

  "mcmovge.ew" should "preserve old destination when predicate is false" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i - 8))
      val b = (0 until 16).map(i => BigInt(100 + i))
      val d = (0 until 16).map(i => BigInt(200 + i))
      setup(dut, a, b, d)
      dut.io.instr.poke(instr("mcmovge.ew", 1, 0, 2).U)
      val exp = a.zip(b).zip(d).map { case ((x, y), old) =>
        if (signed(x) >= 0) y else old
      }
      dut.io.mWriteData.expect(pack(exp).U(512.W))
    }
  }

  "mselge.ew" should "write semantic zero when predicate is false" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i - 8))
      val b = (0 until 16).map(i => BigInt(100 + i))
      setup(dut, a, b, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mselge.ew", 1, 0, 2).U)
      val exp = a.zip(b).map { case (x, y) => if (signed(x) >= 0) y else BigInt(0) }
      dut.io.mWriteData.expect(pack(exp).U(512.W))
    }
  }
}
