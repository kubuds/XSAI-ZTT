// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttStateExecTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec state management"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def setup(dut: ZttExec, m0: Seq[BigInt], acc: Seq[BigInt]): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(0.U)
    dut.io.rs2.poke(0.U)
    dut.io.mData0.poke(pack(m0).U(512.W))
    dut.io.mData1.poke(0.U(512.W))
    dut.io.mData2.poke(0.U(512.W))
    dut.io.accData.poke(pack(acc).U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String, ms2: Int, ms1: Int, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(ms2) << 20) | (BigInt(ms1) << 15) | (BigInt(md) << 7)

  "mmov.a.m" should "copy an M square to Acc" in {
    test(new ZttExec) { dut =>
      val m = (0 until 16).map(i => BigInt(i + 1))
      setup(dut, m, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mmov.a.m", 0, 0, 1).U)
      dut.io.accWen.expect(true.B)
      dut.io.mWriteEn.expect(false.B)
      dut.io.accWriteData.expect(pack(m).U(512.W))
    }
  }

  "mmov.m.m and mrowid/mcolid" should "copy and generate indices" in {
    test(new ZttExec) { dut =>
      val m = (0 until 16).map(i => BigInt(i + 100))
      setup(dut, m, Seq.fill(16)(0))
      dut.io.instr.poke(instr("mmov.m.m", 0, 0, 2).U)
      dut.io.mWriteEn.expect(true.B)
      dut.io.mWriteData.expect(pack(m).U(512.W))

      dut.io.instr.poke(instr("mrowid.ew", 0, 0, 2).U)
      val rows = (0 until 16).map(i => BigInt(i / 4))
      dut.io.mWriteData.expect(pack(rows).U(512.W))

      dut.io.instr.poke(instr("mcolid.ew", 0, 0, 2).U)
      val cols = (0 until 16).map(i => BigInt(i % 4))
      dut.io.mWriteData.expect(pack(cols).U(512.W))
    }
  }

  "mzero" should "clear M and Acc" in {
    test(new ZttExec) { dut =>
      val m = (0 until 16).map(i => BigInt(i + 1))
      setup(dut, m, m)
      dut.io.instr.poke(instr("mzero.2d.m", 0, 0, 2).U)
      dut.io.mWriteEn.expect(true.B)
      dut.io.mWriteData.expect(0.U(512.W))
      dut.io.instr.poke(instr("mzero.2d.acc", 0, 0, 1).U)
      dut.io.accWen.expect(true.B)
      dut.io.accWriteData.expect(0.U(512.W))
    }
  }
}
