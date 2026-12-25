// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttFrintTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec frint"

  private def f32(x: Float): BigInt =
    BigInt(java.lang.Float.floatToIntBits(x)) & BigInt("ffffffff", 16)

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, xs: Seq[BigInt]): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(0.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(xs).U(512.W))
    dut.io.mData1.poke(0.U(512.W))
    dut.io.mData2.poke(0.U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.fp32.U)
    dut.io.md1.poke(ZttType.fp32.U)
    dut.io.md2.poke(ZttType.fp32.U)
    dut.io.adType.poke(ZttType.fp32.U)
    dut.io.amestype.poke(ZttType.fp32.U)
  }

  private def instr(name: String): BigInt =
    ZttDecode.byName(name).value | (BigInt(0) << 15) | (BigInt(2) << 7)

  private def expected(values: Seq[Float], mode: String): Seq[BigInt] = {
    values.map { x =>
      val d = x.toDouble
      val rounded: Double = mode match {
        case "m" => math.floor(d)
        case "n" => math.rint(d)
        case "p" => math.ceil(d)
        case "z" => if (d < 0) math.ceil(d) else math.floor(d)
      }
      f32(rounded.toFloat)
    }
  }

  "mfrintm/n/p/z" should "round FP32 values correctly" in {
    val values = Seq(1.5f, -1.5f, 2.5f, -2.5f, 0.5f, -0.5f, 0.25f, -0.25f,
      2.0f, -2.0f, 1.75f, -1.75f, 0.0f, -0.0f, 16777216.0f, -16777216.0f)
    test(new ZttExec) { dut =>
      for ((mode, name) <- Seq("m" -> "mfrintm.ew", "n" -> "mfrintn.ew",
        "p" -> "mfrintp.ew", "z" -> "mfrintz.ew")) {
        setup(dut, values.map(f32))
        dut.io.instr.poke(instr(name).U)
        dut.io.mWriteEn.expect(true.B)
        dut.io.mWriteData.expect(pack(expected(values, mode)).U(512.W))
      }
    }
  }
}
