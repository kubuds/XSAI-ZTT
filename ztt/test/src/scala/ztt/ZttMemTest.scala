// Copyright (c) 2026 Futaba KUBUDS

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttMemTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttMem"

  private def pack(xs: Seq[BigInt]): BigInt =
    xs.zipWithIndex.map { case (x, i) => (x & BigInt("ffffffff", 16)) << (32 * i) }.sum

  private def instr(name: String, md: Int): BigInt =
    ZttDecode.byName(name).value | (BigInt(md) << 7)

  private def start(dut: ZttMem, name: String, base: BigInt, stride: BigInt = 0,
                    mdType: BigInt = ZttType.int32, mData: Seq[BigInt] = Seq.fill(16)(0)): Unit = {
    dut.io.memReqReady.poke(true.B)
    dut.io.owned.poke(true.B)
    dut.io.memRdata.poke(0.U(32.W))
    dut.io.mdType.poke(mdType.U)
    dut.io.instr.poke(instr(name, 0).U)
    dut.io.rs1.poke(base.U)
    dut.io.rs2.poke(stride.U)
    dut.io.mData.poke(pack(mData).U(512.W))
    dut.io.start.poke(true.B)
    dut.clock.step()
    dut.io.start.poke(false.B)
  }

  private def collectLoad(dut: ZttMem, mem: collection.mutable.ArrayBuffer[BigInt]): Option[BigInt] = {
    var guard = 0
    while (dut.io.done.peek().litValue == 0 && guard < 100) {
      if (dut.io.memReqValid.peek().litValue == 1) {
        val a = dut.io.memReqAddr.peek().litValue.toInt
        dut.io.memRdata.poke(mem(a / 4).U(32.W))
      }
      dut.clock.step()
      guard += 1
    }
    val data = dut.io.mWriteData.peek().litValue
    val en = dut.io.mWriteEn.peek().litValue
    dut.clock.step()
    if (en == 1) Some(data) else None
  }

  private def collectStore(dut: ZttMem, mem: collection.mutable.ArrayBuffer[BigInt]): Unit = {
    var guard = 0
    while (dut.io.done.peek().litValue == 0 && guard < 100) {
      if (dut.io.memReqValid.peek().litValue == 1 && dut.io.memReqWrite.peek().litValue == 1) {
        val a = dut.io.memReqAddr.peek().litValue.toInt
        mem(a / 4) = dut.io.memReqWdata.peek().litValue
      }
      dut.clock.step()
      guard += 1
    }
    dut.clock.step()
  }

  private def newMem(): collection.mutable.ArrayBuffer[BigInt] = {
    val a = collection.mutable.ArrayBuffer.fill(512)(BigInt(0))
    for (i <- 0 until 64) a(64 + i) = BigInt(64 + i)
    a
  }

  "mls.rm/mss.rm" should "move a row-major square" in {
    test(new ZttMem) { dut =>
      val mem = newMem()
      val src = (0 until 16).map(i => BigInt(64 + i))
      start(dut, "mls.rm", 0x100, mdType = ZttType.int32)
      val loaded = collectLoad(dut, mem)
      assert(loaded.contains(pack(src)))

      val storeData = (0 until 16).map(i => BigInt(0x80 + i))
      start(dut, "mss.rm", 0x200, mData = storeData)
      collectStore(dut, mem)
      assert((0 until 16).map(i => mem(128 + i)) == storeData)
    }
  }

  "mls.cm" should "read column-major input" in {
    test(new ZttMem) { dut =>
      val mem = newMem()
      val expected = (0 until 16).map(i => BigInt(i + 1))
      for (i <- 0 until 4; j <- 0 until 4) mem(64 + j * 4 + i) = expected(i * 4 + j)
      start(dut, "mls.cm", 0x100)
      assert(collectLoad(dut, mem).contains(pack(expected)))
    }
  }

  "mls.st/mls.tst" should "apply row and column strides" in {
    test(new ZttMem) { dut =>
      val mem = newMem()
      val expected = (0 until 16).map(i => BigInt(0x200 + i))
      for (i <- 0 until 4; j <- 0 until 4) mem(64 + i * 8 + j) = expected(i * 4 + j)
      start(dut, "mls.st", 0x100, stride = 32)
      assert(collectLoad(dut, mem).contains(pack(expected)))

      val mem2 = newMem()
      for (i <- 0 until 4; j <- 0 until 4) mem2(64 + j * 8 + i) = expected(i * 4 + j)
      start(dut, "mls.tst", 0x100, stride = 32)
      assert(collectLoad(dut, mem2).contains(pack(expected)))
    }
  }

  "mls.1r" should "ignore the datatype" in {
    test(new ZttMem) { dut =>
      val mem = newMem()
      start(dut, "mls.1r", 0x100, mdType = ZttType.fp32)
      assert(collectLoad(dut, mem).contains(pack((0 until 16).map(i => BigInt(64 + i)))))
    }
  }

  "mss.cm/mss.st/mss.tst/mss.1r" should "write each layout" in {
    test(new ZttMem) { dut =>
      val data = (0 until 16).map(i => BigInt(0x80 + i))
      val cm = collection.mutable.ArrayBuffer.fill(512)(BigInt(0))
      start(dut, "mss.cm", 0x100, mData = data)
      collectStore(dut, cm)
      for (i <- 0 until 4; j <- 0 until 4) assert(cm(64 + j * 4 + i) == data(i * 4 + j))

      val st = collection.mutable.ArrayBuffer.fill(512)(BigInt(0))
      start(dut, "mss.st", 0x100, stride = 32, mData = data)
      collectStore(dut, st)
      for (i <- 0 until 4; j <- 0 until 4) assert(st(64 + i * 8 + j) == data(i * 4 + j))

      val tst = collection.mutable.ArrayBuffer.fill(512)(BigInt(0))
      start(dut, "mss.tst", 0x100, stride = 32, mData = data)
      collectStore(dut, tst)
      for (i <- 0 until 4; j <- 0 until 4) assert(tst(64 + j * 8 + i) == data(i * 4 + j))

      val r1 = collection.mutable.ArrayBuffer.fill(512)(BigInt(0))
      start(dut, "mss.1r", 0x100, mData = data)
      collectStore(dut, r1)
      for (i <- 0 until 16) assert(r1(64 + i) == data(i))
    }
  }

  "memory checks" should "report alignment and unsupported types" in {
    test(new ZttMem) { dut =>
      val mem = newMem()
      start(dut, "mls.rm", 0x102)
      var guard = 0
      while (dut.io.done.peek().litValue == 0 && guard < 20) { dut.clock.step(); guard += 1 }
      dut.io.misaligned.expect(true.B)
      dut.io.mWriteEn.expect(false.B)
      dut.clock.step()

      start(dut, "mls.rm", 0x100, mdType = ZttType.fp32)
      guard = 0
      while (dut.io.done.peek().litValue == 0 && guard < 20) { dut.clock.step(); guard += 1 }
      dut.io.unSet.expect(true.B)
      dut.io.mWriteEn.expect(false.B)
    }
  }
}
