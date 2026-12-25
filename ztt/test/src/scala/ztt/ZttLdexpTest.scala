// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttLdexpTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec ldexp"

  private def f32(x: Float): BigInt =
    BigInt(java.lang.Float.floatToIntBits(x)) & BigInt("ffffffff", 16)

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, a: Seq[Float], b: Seq[Int], scalar: Int = 0,
                    d: Seq[Float] = Seq.fill(16)(0f)): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke((scalar & -1).toLong.U(64.W))
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(a.map(f32)).U(512.W))
    dut.io.mData1.poke(pack(b.map(x => BigInt(x & -1))).U(512.W))
    dut.io.mData2.poke(pack(d.map(f32)).U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.fp32.U)
    dut.io.md1.poke(ZttType.fp32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.fp32.U)
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(md) << 7)

  private def expectScaled(dut: ZttExec, a: Seq[Float], b: Seq[Int]): Unit = {
    val exp = a.zip(b).map { case (x, e) =>
      f32(Math.scalb(x.toDouble, e).toFloat)
    }
    dut.io.mWriteData.expect(pack(exp).U(512.W))
  }

  "mldexp.ew/mrdexp.ew" should "scale by integer exponents" in {
    val a = Seq(1.5f, -3.0f, 2.0f, 0.0f, -0.0f, 1.0f, java.lang.Float.MIN_VALUE, -java.lang.Float.MIN_VALUE,
      1.0f, 1.0f, 1.0f, 1.0f, java.lang.Float.POSITIVE_INFINITY, java.lang.Float.NEGATIVE_INFINITY,
      java.lang.Float.NaN, java.lang.Float.MAX_VALUE)
    val b = Seq(2, -2, 10, 5, -5, 0, 1, 1, -126, -127, -149, -150, 10, -10, 1, 1)
    test(new ZttExec) { dut =>
      setup(dut, a, b)
      dut.io.instr.poke(instr("mldexp.ew", 2).U)
      expectScaled(dut, a, b)

      dut.io.instr.poke(instr("mrdexp.ew", 2).U)
      expectScaled(dut, a, b.map(-_))
    }
  }

  "mldexpacc/mrdexpacc" should "add the scaled source to the old destination" in {
    val a = Seq(1.5f, -3.0f, 2.0f, 0.5f, 1.0f, 4.0f, 0.0f, -0.0f,
      1.25f, -1.25f, 2.5f, -2.5f, 1.0f, -1.0f, 3.0f, -3.0f)
    val b = Seq(2, -2, 3, -1, 0, 1, 2, -2, 1, -1, 2, -2, 3, -3, 0, 0)
    val d = Seq(1.0f, 2.0f, -1.0f, 0.5f, 3.0f, -2.0f, 4.0f, -4.0f,
      0.25f, 0.25f, -0.5f, -0.5f, 1.5f, 1.5f, -2.0f, 2.0f)
    test(new ZttExec) { dut =>
      setup(dut, a, b, d = d)
      dut.io.instr.poke(instr("mldexpacc.ew", 2).U)
      val exp = (0 until 16).map { i => (Math.scalb(a(i).toDouble, b(i)).toFloat + d(i)).toFloat }
      dut.io.mWriteData.expect(pack(exp.map(f32)).U(512.W))

      setup(dut, a, b, d = d)
      dut.io.instr.poke(instr("mrdexpacc.ew", 2).U)
      val expR = (0 until 16).map { i => (Math.scalb(a(i).toDouble, -b(i)).toFloat + d(i)).toFloat }
      dut.io.mWriteData.expect(pack(expR.map(f32)).U(512.W))
    }
  }

  "mldexpacc.ew.x" should "use the scalar exponent and old destination" in {
    val a = Seq(1.5f, -3.0f, 2.0f, 0.5f, 1.0f, 4.0f, 0.0f, -0.0f,
      1.25f, -1.25f, 2.5f, -2.5f, 1.0f, -1.0f, 3.0f, -3.0f)
    val d = Seq(1.0f, 2.0f, -1.0f, 0.5f, 3.0f, -2.0f, 4.0f, -4.0f,
      0.25f, 0.25f, -0.5f, -0.5f, 1.5f, 1.5f, -2.0f, 2.0f)
    test(new ZttExec) { dut =>
      setup(dut, a, Seq.fill(16)(0), scalar = 2, d = d)
      dut.io.instr.poke(instr("mldexpacc.ew.x", 2).U)
      val exp = (0 until 16).map { i => (Math.scalb(a(i).toDouble, 2).toFloat + d(i)).toFloat }
      dut.io.mWriteData.expect(pack(exp.map(f32)).U(512.W))
    }
  }

  "mldexp.ew.x" should "use the scalar exponent" in {
    val a = Seq(1.5f, -3.0f, 2.0f, 1.25f, 0.0f, -0.0f, 1.0f, -1.0f,
      2.0f, -2.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f)
    val b = Seq.fill(16)(3)
    test(new ZttExec) { dut =>
      setup(dut, a, Seq.fill(16)(0), scalar = 3)
      dut.io.instr.poke(instr("mldexp.ew.x", 2).U)
      expectScaled(dut, a, b)
    }
  }
}
