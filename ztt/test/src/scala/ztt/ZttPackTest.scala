// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttPackTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec pack/unpack"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, src: Seq[BigInt], old: BigInt, md0: BigInt, md2: BigInt): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(1.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(src).U(512.W))
    dut.io.mData1.poke(0.U(512.W))
    dut.io.mData2.poke(old.U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(md0.U)
    dut.io.md1.poke(md0.U)
    dut.io.md2.poke(md2.U)
    dut.io.adType.poke(md0.U)
    dut.io.amestype.poke(md2.U)
  }

  private def instr(name: String, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(md) << 7)

  "mpack int8/int16" should "replace one packed slot" in {
    test(new ZttExec) { dut =>
      val src = (0 until 16).map(i => BigInt(0x100 + i))
      val oldBytes = (0 until 64).map(i => BigInt(0xaa))
      setup(dut, src, oldBytes.zipWithIndex.map { case (b, i) => b << (8 * i) }.sum, ZttType.int8, ZttType.int32)
      dut.io.instr.poke(instr("mpack.ew.x", 2).U)
      val exp = oldBytes.zipWithIndex.map { case (b, i) =>
        if (i >= 16 && i < 32) BigInt(i - 16) else b
      }
      dut.io.mWriteData.expect(exp.zipWithIndex.map { case (b, i) => b << (8 * i) }.sum.U(512.W))

      val src16 = (0 until 16).map(i => BigInt(0x200 + i))
      val oldHalf = (0 until 32).map(i => BigInt(0xbbbb))
      setup(dut, src16, oldHalf.zipWithIndex.map { case (h, i) => h << (16 * i) }.sum, ZttType.int16, ZttType.int32)
      dut.io.instr.poke(instr("mpack.ew.x", 2).U)
      val exp16 = oldHalf.zipWithIndex.map { case (h, i) =>
        if (i >= 16) BigInt(0x200 + (i - 16)) else h
      }
      dut.io.mWriteData.expect(exp16.zipWithIndex.map { case (h, i) => h << (16 * i) }.sum.U(512.W))
    }
  }

  "munpack int8/int16" should "extend one packed slot" in {
    test(new ZttExec) { dut =>
      val bytes = (0 until 64).map(i => BigInt((0x80 + i) & 0xff))
      val packedBytes = bytes.zipWithIndex.map { case (b, i) => b << (8 * i) }.sum
      setup(dut, Seq.fill(16)(0), 0, ZttType.int32, ZttType.int8)
      dut.io.mData0.poke(packedBytes.U(512.W))
      dut.io.instr.poke(instr("munpack.ew.x", 2).U)
      val exp = (0 until 16).map { i =>
        val b = bytes(16 + i)
        if (b.testBit(7)) b | BigInt("ffffff00", 16) else b
      }
      dut.io.mWriteData.expect(pack(exp).U(512.W))

      val halfs = (0 until 32).map(i => BigInt((0x8000 + i) & 0xffff))
      val packedHalf = halfs.zipWithIndex.map { case (h, i) => h << (16 * i) }.sum
      setup(dut, Seq.fill(16)(0), 0, ZttType.int32, ZttType.int16)
      dut.io.mData0.poke(packedHalf.U(512.W))
      dut.io.instr.poke(instr("munpack.ew.x", 2).U)
      val exp16 = (0 until 16).map { i =>
        val h = halfs(16 + i)
        if (h.testBit(15)) h | BigInt("ffff0000", 16) else h
      }
      dut.io.mWriteData.expect(pack(exp16).U(512.W))
    }
  }
}
