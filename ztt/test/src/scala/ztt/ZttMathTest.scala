// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttMathTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttMath"

  private def f32(x: Float): BigInt =
    BigInt(java.lang.Float.floatToIntBits(x)) & BigInt("ffffffff", 16)

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def run(dut: ZttMath, name: String, xs: Seq[Float]): BigInt = {
    dut.io.owned.poke(true.B)
    dut.io.instr.poke((ZttDecode.byName(name).value | (BigInt(2) << 7)).U)
    dut.io.mData.poke(pack(xs.map(f32)).U(512.W))
    dut.io.srcType.poke(ZttType.fp32.U)
    dut.io.dstType.poke(ZttType.fp32.U)
    dut.io.start.poke(true.B)
    dut.clock.step()
    dut.io.start.poke(false.B)
    var guard = 0
    while (dut.io.done.peek().litValue == 0 && guard < 20000) {
      dut.clock.step()
      guard += 1
    }
    val data = dut.io.mWriteData.peek().litValue
    dut.clock.step()
    data
  }

  "mrec" should "compute FP32 reciprocal" in {
    val xs = Seq(2.0f, 4.0f, -2.0f, 0.5f, 1.0f, -1.0f, 0.25f, 8.0f,
      16.0f, 3.0f, -3.0f, 0.125f, 0.0625f, 5.0f, -5.0f, 32.0f)
    test(new ZttMath) { dut =>
      val data = run(dut, "mrec.ew", xs)
      val exp = xs.map(x => f32(1.0f / x))
      assert(data == pack(exp), s"mrec mismatch: ${data.toString(16)}")
    }
  }

  "msqrt" should "compute FP32 square root" in {
    val xs = Seq(4.0f, 9.0f, 16.0f, 0.25f, 1.0f, 2.25f, 0.0f, 100.0f,
      0.01f, 25.0f, 64.0f, 0.5f, 3.0f, 7.0f, 144.0f, 2.0f)
    test(new ZttMath) { dut =>
      val data = run(dut, "msqrt.ew", xs)
      val exp = xs.map(x => f32(Math.sqrt(x.toDouble).toFloat))
      assert(data == pack(exp), s"msqrt mismatch: ${data.toString(16)}")
    }
  }

  "mrsqrt" should "compute FP32 reciprocal square root" in {
    val xs = Seq(4.0f, 9.0f, 16.0f, 0.25f, 1.0f, 2.25f, 0.5f, 100.0f,
      0.01f, 25.0f, 64.0f, 3.0f, 7.0f, 144.0f, 2.0f, 8.0f)
    test(new ZttMath) { dut =>
      val data = run(dut, "mrsqrt.ew", xs)
      val exp = xs.map(x => f32(1.0f / Math.sqrt(x.toDouble).toFloat))
      assert(data == pack(exp), s"mrsqrt mismatch: ${data.toString(16)}")
    }
  }

  "mlog2" should "approximate FP32 base-2 logarithm" in {
    val xs = Seq(1.0f, 2.0f, 4.0f, 8.0f, 0.5f, 0.25f, 3.0f, 10.0f,
      0.1f, 100.0f, 1.0e-30f, 1.0e30f, 0.0f, -0.0f, -1.0f, java.lang.Float.POSITIVE_INFINITY)
    test(new ZttMath) { dut =>
      val data = run(dut, "mlog2.ew", xs)
      val expected = xs.map { x =>
        if (x == 0.0f) java.lang.Float.NEGATIVE_INFINITY
        else if (x < 0.0f) java.lang.Float.NaN
        else (Math.log(x.toDouble) / Math.log(2.0)).toFloat
      }
      for (i <- xs.indices) {
        val actual = ((data >> (32 * i)) & BigInt("ffffffff", 16)).toInt
        val exp = f32(expected(i)).toInt
        val a = java.lang.Float.intBitsToFloat(actual)
        val e = java.lang.Float.intBitsToFloat(exp)
        val ok = if (e.isInfinite) a == e
          else if (e.isNaN) a.isNaN
          else math.abs(a.toDouble - e.toDouble) <= 8.0 * java.lang.Math.ulp(e)
        assert(ok, s"lane $i x=${xs(i)} actual=${actual.toHexString} expected=${exp.toHexString}")
      }
    }
  }

  "mexp2" should "approximate FP32 powers of two" in {
    val xs = Seq(0.0f, 1.0f, 2.0f, -1.0f, -2.0f, 0.5f, -0.5f, 3.0f,
      10.0f, -10.0f, 128.0f, -150.0f, -149.0f, 0.25f, 1.5f, -3.5f)
    test(new ZttMath) { dut =>
      val data = run(dut, "mexp2.ew", xs)
      val expected = xs.map(x => f32(Math.pow(2.0, x.toDouble).toFloat))
      for (i <- xs.indices) {
        val actual = ((data >> (32 * i)) & BigInt("ffffffff", 16)).toInt
        val exp = expected(i).toInt
        val a = java.lang.Float.intBitsToFloat(actual)
        val e = java.lang.Float.intBitsToFloat(exp)
        val ok = if (e.isInfinite) a == e else math.abs(a.toDouble - e.toDouble) <= 8.0 * java.lang.Math.ulp(e)
        assert(ok, s"lane $i x=${xs(i)} actual=${actual.toHexString} expected=${exp.toHexString}")
      }
    }
  }
}
