// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttZipTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec zip/unzip"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, a: Seq[BigInt], b: Seq[BigInt]): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(0.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(a).U(512.W))
    dut.io.mData1.poke(pack(b).U(512.W))
    dut.io.mData2.poke(0.U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String, ms2: Int, ms1: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(ms2) << 20) | (BigInt(ms1) << 15)

  "mcolzip/mcolunzip" should "interleave and deinterleave columns" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i))
      val b = (0 until 16).map(i => BigInt(100 + i))
      setup(dut, a, b)
      dut.io.instr.poke(instr("mcolzip.ew", 1, 0).U)
      val z0 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (c % 2 == 0) a(r * 4 + c / 2) else b(r * 4 + (c - 1) / 2)
      }
      val z1 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (c % 2 == 0) a(r * 4 + 2 + c / 2) else b(r * 4 + 2 + (c - 1) / 2)
      }
      dut.io.mWriteEn.expect(true.B)
      dut.io.mWriteEn1.expect(true.B)
      dut.io.mWriteData.expect(pack(z0).U(512.W))
      dut.io.mWriteData1.expect(pack(z1).U(512.W))

      setup(dut, a, b)
      dut.io.instr.poke(instr("mcolunzip.ew", 1, 0).U)
      val u0 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (c < 2) a(r * 4 + 2 * c) else b(r * 4 + 2 * (c - 2))
      }
      val u1 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (c < 2) a(r * 4 + 2 * c + 1) else b(r * 4 + 2 * (c - 2) + 1)
      }
      dut.io.mWriteData.expect(pack(u0).U(512.W))
      dut.io.mWriteData1.expect(pack(u1).U(512.W))
    }
  }

  "mrowzip/mrowunzip" should "interleave and deinterleave rows" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i))
      val b = (0 until 16).map(i => BigInt(100 + i))
      setup(dut, a, b)
      dut.io.instr.poke(instr("mrowzip.ew", 1, 0).U)
      val z0 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (r % 2 == 0) a((r / 2) * 4 + c) else b(((r - 1) / 2) * 4 + c)
      }
      val z1 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (r % 2 == 0) a((2 + r / 2) * 4 + c) else b((2 + (r - 1) / 2) * 4 + c)
      }
      dut.io.mWriteData.expect(pack(z0).U(512.W))
      dut.io.mWriteData1.expect(pack(z1).U(512.W))

      setup(dut, a, b)
      dut.io.instr.poke(instr("mrowunzip.ew", 1, 0).U)
      val u0 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (r < 2) a(2 * r * 4 + c) else b(2 * (r - 2) * 4 + c)
      }
      val u1 = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        if (r < 2) a((2 * r + 1) * 4 + c) else b((2 * (r - 2) + 1) * 4 + c)
      }
      dut.io.mWriteData.expect(pack(u0).U(512.W))
      dut.io.mWriteData1.expect(pack(u1).U(512.W))
    }
  }

  "zip/unzip" should "reject equal source registers" in {
    test(new ZttExec) { dut =>
      setup(dut, (0 until 16).map(BigInt(_)), (0 until 16).map(BigInt(_)))
      dut.io.instr.poke(instr("mcolzip.ew", 1, 1).U)
      dut.io.illegal.expect(true.B)
      dut.io.mWriteEn.expect(false.B)
      dut.io.mWriteEn1.expect(false.B)
    }
  }
}
