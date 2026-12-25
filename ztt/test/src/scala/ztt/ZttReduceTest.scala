// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttReduceTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec reduction and prefix"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, a: Seq[BigInt]): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(0.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(a).U(512.W))
    dut.io.mData1.poke(0.U(512.W))
    dut.io.mData2.poke(0.U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String, ms2: Int, ms1: Int, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(ms2) << 20) | (BigInt(ms1) << 15) | (BigInt(md) << 7)

  "prefix and reduction" should "match row/column semantics" in {
    test(new ZttExec) { dut =>
      val a = (0 until 16).map(i => BigInt(i + 1))
      setup(dut, a)
      val pos = ZttDecode.byName("mprefixadd.row")
      dut.io.instr.poke((pos.value | (BigInt(0) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      val prefixRow = (0 until 16).map { i =>
        (0 to (i % 4)).map(k => BigInt(i / 4 * 4 + k + 1)).sum
      }
      dut.io.mWriteData.expect(pack(prefixRow).U(512.W))

      val pom = ZttDecode.byName("mprefixmax.col")
      dut.io.instr.poke((pom.value | (BigInt(0) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      val prefixMaxCol = (0 until 16).map { i =>
        (0 to (i / 4)).map(k => BigInt(k * 4 + (i % 4) + 1)).max
      }
      dut.io.mWriteData.expect(pack(prefixMaxCol).U(512.W))

      val rar = ZttDecode.byName("mreduceadd.row")
      dut.io.instr.poke((rar.value | (BigInt(0) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      val rowSum = (0 until 4).map(r => (0 until 4).map(c => BigInt(r * 4 + c + 1)).sum)
      dut.io.mWriteData.expect(pack((0 until 16).map(i => rowSum(i / 4))).U(512.W))

      val rmc = ZttDecode.byName("mreducemax.col")
      dut.io.instr.poke((rmc.value | (BigInt(0) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      val colMax = (0 until 4).map(c => (0 until 4).map(r => BigInt(r * 4 + c + 1)).max)
      dut.io.mWriteData.expect(pack((0 until 16).map(i => colMax(i % 4))).U(512.W))

      val rmin = ZttDecode.byName("mreducemin.row")
      dut.io.instr.poke((rmin.value | (BigInt(0) << 20) | (BigInt(0) << 15) | (BigInt(2) << 7)).U)
      val rowMin = (0 until 4).map(r => (0 until 4).map(c => BigInt(r * 4 + c + 1)).min)
      dut.io.mWriteData.expect(pack((0 until 16).map(i => rowMin(i / 4))).U(512.W))
    }
  }
}
