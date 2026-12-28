// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttMoveTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttExec move/convert"

  private def pack32(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def packBytes(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & 0xff) << (8 * i) }.sum

  private def setup(dut: ZttExec, m0: BigInt, m1: BigInt, m2: BigInt,
                    rs1: BigInt = 0, rs2: BigInt = 0): Unit = {
    dut.io.owned.poke(true.B)
    dut.io.rs1.poke(rs1.U)
    dut.io.rs2.poke(rs2.U)
    dut.io.mData0.poke(m0.U(512.W))
    dut.io.mData1.poke(m1.U(512.W))
    dut.io.mData2.poke(m2.U(512.W))
    dut.io.accData.poke(0.U(512.W))
    dut.io.md0.poke(ZttType.int32.U)
    dut.io.md1.poke(ZttType.int32.U)
    dut.io.md2.poke(ZttType.int32.U)
    dut.io.adType.poke(ZttType.int32.U)
    dut.io.amestype.poke(ZttType.int32.U)
  }

  private def instr(name: String, ms2: Int, ms1: Int, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(ms2) << 20) | (BigInt(ms1) << 15) | (BigInt(md) << 7)

  "mbcast and mconv" should "broadcast and copy int32 squares" in {
    test(new ZttExec) { dut =>
      setup(dut, pack32((0 until 16).map(i => BigInt(i))), 0, 0, rs1 = 0x12345678L, rs2 = ZttType.int32)
      dut.io.instr.poke(instr("mbcast.m.x", 0, 0, 2).U)
      dut.io.mWriteEn.expect(true.B)
      dut.io.mWriteData.expect(pack32(Seq.fill(16)(BigInt(0x12345678L))).U(512.W))

      val src = (0 until 16).map(i => BigInt(0x100 + i))
      setup(dut, pack32(src), 0, 0)
      dut.io.instr.poke(instr("mconv.ew", 0, 0, 2).U)
      dut.io.mWriteEn.expect(true.B)
      dut.io.mWriteData.expect(pack32(src).U(512.W))
    }
  }

  "mmove8/16/32/64.m.x" should "replace the selected element bit slice" in {
    test(new ZttExec) { dut =>
      val oldBytes = (0 until 64).map(i => BigInt(i))
      setup(dut, 0, 0, packBytes(oldBytes), rs1 = 5, rs2 = 0xab)
      dut.io.instr.poke(instr("mmove8.m.x", 0, 0, 2).U)
      val expectedBytes = oldBytes.updated(5, BigInt(0xab))
      dut.io.mWriteData.expect(packBytes(expectedBytes).U(512.W))

      val oldWords = (0 until 16).map(i => BigInt(0x1000 + i))
      setup(dut, 0, 0, pack32(oldWords), rs1 = 5, rs2 = 0xdeadbeefL)
      dut.io.instr.poke(instr("mmove32.m.x", 0, 0, 2).U)
      dut.io.mWriteData.expect(pack32(oldWords.updated(5, BigInt(0xdeadbeefL))).U(512.W))

      setup(dut, 0, 0, BigInt(0), rs1 = 2, rs2 = BigInt("1122334455667788", 16))
      dut.io.instr.poke(instr("mmove64.m.x", 0, 0, 2).U)
      dut.io.mWriteData.expect((BigInt("1122334455667788", 16) << 128).U(512.W))
    }
  }

  "mmove*.x.m" should "select the M source from field 19:15" in {
    test(new ZttExec) { dut =>
      val words = (0 until 16).map(i => BigInt(0x500 + i))
      setup(dut, pack32(words), 0, 0, rs1 = 0)
      // ms2=20 is the GPR position field; ms1=1 is the M source field.
      // The position register number must not be treated as an M index.
      dut.io.instr.poke(instr("mmove32.x.m", 20, 1, 5).U)
      dut.io.mReadAddr0.expect(1.U)
      dut.io.illegal.expect(false.B)
    }
  }

  "mmove8/16/32/64.x.m" should "read the selected element zero-extended" in {
    test(new ZttExec) { dut =>
      val bytes = (0 until 64).map(i => BigInt(0x30 + i))
      setup(dut, packBytes(bytes), 0, 0, rs1 = 7)
      dut.io.instr.poke(instr("mmove8.x.m", 1, 0, 5).U)
      dut.io.gprWen.expect(true.B)
      dut.io.gprAddr.expect(5.U)
      dut.io.gprData.expect(bytes(7).U(64.W))

      val words16 = (0 until 32).map(i => BigInt(0x200 + i))
      val m16 = words16.zipWithIndex.map { case (x, i) => x << (16 * i) }.sum
      setup(dut, m16, 0, 0, rs1 = 3)
      dut.io.instr.poke(instr("mmove16.x.m", 1, 0, 5).U)
      dut.io.gprData.expect(words16(3).U(64.W))

      val words32 = (0 until 16).map(i => BigInt(0x400 + i))
      setup(dut, pack32(words32), 0, 0, rs1 = 5)
      dut.io.instr.poke(instr("mmove32.x.m", 1, 0, 5).U)
      dut.io.gprData.expect(words32(5).U(64.W))

      val words64 = (0 until 8).map(i => BigInt(0x800 + i))
      val m64 = words64.zipWithIndex.map { case (x, i) => x << (64 * i) }.sum
      setup(dut, m64, 0, 0, rs1 = 2)
      dut.io.instr.poke(instr("mmove64.x.m", 1, 0, 5).U)
      dut.io.gprData.expect(words64(2).U(64.W))
    }
  }
}
