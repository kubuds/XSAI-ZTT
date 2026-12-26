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
    dut.io.mDataB.poke(0.U(512.W))
    dut.io.scalar.poke(0.U)
    dut.io.srcType.poke(ZttType.fp32.U)
    dut.io.bType.poke(ZttType.fp32.U)
    dut.io.scalarType.poke(ZttType.fp32.U)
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

  private def runTwo(dut: ZttMath, name: String, a: Seq[Float], b: Seq[Float], scalar: Float): BigInt = {
    dut.io.owned.poke(true.B)
    dut.io.instr.poke((ZttDecode.byName(name).value | (BigInt(2) << 7)).U)
    dut.io.mData.poke(pack(a.map(f32)).U(512.W))
    dut.io.mDataB.poke(pack(b.map(f32)).U(512.W))
    dut.io.scalar.poke(f32(scalar).U)
    dut.io.srcType.poke(ZttType.fp32.U)
    dut.io.bType.poke(ZttType.fp32.U)
    dut.io.scalarType.poke(ZttType.fp32.U)
    dut.io.dstType.poke(ZttType.fp32.U)
    dut.io.start.poke(true.B)
    dut.clock.step()
    dut.io.start.poke(false.B)
    var guard = 0
    while (dut.io.done.peek().litValue == 0 && guard < 1000) {
      dut.clock.step()
      guard += 1
    }
    val data = dut.io.mWriteData.peek().litValue
    dut.clock.step()
    data
  }

  "mlog2sub/msublog2" should "combine log2(abs) with matrix or scalar bias" in {
    val a = Seq(1.0f, 2.0f, 4.0f, 8.0f, 0.5f, 0.25f, 3.0f, 10.0f,
      -1.0f, -2.0f, -4.0f, 0.1f, 100.0f, 0.0f, 2.0f, 16.0f)
    val b = Seq(0.5f, 1.5f, 2.5f, -1.0f, 0.0f, 3.0f, 1.0f, 0.25f,
      1.0f, 2.0f, 0.5f, 3.0f, -2.0f, 1.0f, 0.0f, 1.0f)
    def lg(x: Float) = (Math.log(Math.abs(x.toDouble)) / Math.log(2.0)).toFloat
    test(new ZttMath) { dut =>
      val data = runTwo(dut, "mlog2sub.ew", a, b, 0.0f)
      val exp = a.zip(b).map { case (x, y) => f32((lg(x) - y).toFloat) }
      assert(data == pack(exp), s"mlog2sub mismatch: ${data.toString(16)}")

      val data2 = runTwo(dut, "msublog2.ew", a, b, 0.0f)
      val exp2 = a.zip(b).map { case (x, y) => f32((y - lg(x)).toFloat) }
      assert(data2 == pack(exp2), s"msublog2 mismatch: ${data2.toString(16)}")

      val c = 1.5f
      val data3 = runTwo(dut, "mlog2sub.ew.x", a, b, c)
      val exp3 = b.map { y => f32((lg(y) - c).toFloat) }
      assert(data3 == pack(exp3), s"mlog2sub.x mismatch: ${data3.toString(16)}")

      val data4 = runTwo(dut, "msublog2.ew.x", a, b, c)
      val exp4 = b.map { y => f32((c - lg(y)).toFloat) }
      assert(data4 == pack(exp4), s"msublog2.x mismatch: ${data4.toString(16)}")
    }
  }

  "msin/mcos" should "approximate FP32 sine and cosine" in {
    val xs = Seq(0.0f, -0.0f, 0.5f, 1.0f, -1.0f, Math.PI.toFloat / 2, Math.PI.toFloat,
      -Math.PI.toFloat / 2, 2 * Math.PI.toFloat, 3.0f, -3.0f, 10.0f, -10.0f,
      0.1f, -0.1f, 1.5f)
    test(new ZttMath) { dut =>
      for ((name, fn) <- Seq("msin.ew" -> ((x: Double) => Math.sin(x)),
        "mcos.ew" -> ((x: Double) => Math.cos(x)))) {
        val data = run(dut, name, xs)
        val expected = xs.map(x => f32(fn(x.toDouble).toFloat))
        for (i <- xs.indices) {
          val actual = ((data >> (32 * i)) & BigInt("ffffffff", 16)).toInt
          val exp = expected(i).toInt
          val a = java.lang.Float.intBitsToFloat(actual)
          val e = java.lang.Float.intBitsToFloat(exp)
          val tol = math.max(256.0 * java.lang.Math.ulp(e), 1.0e-6)
          val ok = math.abs(a.toDouble - e.toDouble) <= tol
          assert(ok, s"$name lane $i x=${xs(i)} actual=${actual.toHexString} expected=${exp.toHexString}")
        }
      }
    }
  }

  "mtanh" should "approximate FP32 hyperbolic tangent" in {
    val xs = Seq(0.0f, -0.0f, 0.1f, -0.1f, 0.5f, -0.5f, 1.0f, -1.0f,
      2.0f, -2.0f, 5.0f, -5.0f, 8.0f, -8.0f, 10.0f, -10.0f)
    test(new ZttMath) { dut =>
      val data = run(dut, "mtanh.ew", xs)
      val expected = xs.map(x => f32(Math.tanh(x.toDouble).toFloat))
      for (i <- xs.indices) {
        val actual = ((data >> (32 * i)) & BigInt("ffffffff", 16)).toInt
        val exp = expected(i).toInt
        val a = java.lang.Float.intBitsToFloat(actual)
        val e = java.lang.Float.intBitsToFloat(exp)
        val tol = math.max(256.0 * java.lang.Math.ulp(e), 1.0e-6)
        assert(math.abs(a.toDouble - e.toDouble) <= tol,
          s"mtanh lane $i x=${xs(i)} actual=${actual.toHexString} expected=${exp.toHexString}")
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
