// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttGatherScatterTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec gather/scatter"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, a: Seq[BigInt], b: Seq[BigInt], d: Seq[BigInt]): Unit = {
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
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String): BigInt =
    ZttDecode.byName(name).value | (BigInt(1) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)

  "column/row gather" should "use low index bits per element" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i + 1))
      val b = (0 until 16).map(i => BigInt(0x30 + i))
      setup(dut, a, b, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mcolgather.ew").U)
      val colGather = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        a(r * 4 + (b(i).toInt & 3))
      }
      dut.io.mWriteData.expect(pack(colGather).U(512.W))

      dut.io.instr.poke(instr("mrowgather.ew").U)
      val rowGather = (0 until 16).map { i =>
        val r = i / 4; val c = i % 4
        a((b(i).toInt & 3) * 4 + c)
      }
      dut.io.mWriteData.expect(pack(rowGather).U(512.W))
    }
  }

  "column/row scatter-add" should "stage contributions in row-major order" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i + 1))
      val b = (0 until 16).map(i => BigInt(i % 4))
      val d = (0 until 16).map(i => BigInt(100 + i))
      setup(dut, a, b, d)
      dut.io.instr.poke(instr("mcolscatadd.ew").U)
      val exp = scala.collection.mutable.ArrayBuffer(d: _*)
      for (k <- 0 until 16) {
        val row = k / 4
        val idx = b(k).toInt & 3
        val target = row * 4 + idx
        exp(target) = (exp(target) + a(k)) & BigInt("ffffffff", 16)
      }
      dut.io.mWriteData.expect(pack(exp.toSeq).U(512.W))
    }
  }

  "column scatter-max" should "take the maximum including collisions" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i + 1))
      val b = (0 until 16).map(i => BigInt(0))
      val d = (0 until 16).map(i => BigInt(50 + i))
      setup(dut, a, b, d)
      dut.io.instr.poke(instr("mcolscatmax.ew").U)
      val exp = scala.collection.mutable.ArrayBuffer(d: _*)
      for (k <- 0 until 16) {
        val row = k / 4
        val target = row * 4
        exp(target) = exp(target).max(a(k))
      }
      dut.io.mWriteData.expect(pack(exp.toSeq).U(512.W))
    }
  }
}
