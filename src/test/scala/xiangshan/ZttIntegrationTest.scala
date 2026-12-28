package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.decode.{DecodeUnit, ZttXSDecoder}
import xiangshan.backend.fu.{FuConfig, FuType}
import xiangshan.backend.fu.wrapper.ZttFU
import ztt.{ZttDecode, ZttType}

class ZttIntegrationTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "Ztt XSAI integration"

  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ZttFU" should "elaborate as an XSAI functional unit" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      dut.clock.step()
    }
  }

  "DecodeUnit" should "route a Ztt CSR address to FuType.ztt" in {
    val raw = csrRaw(rd = 1, addr = 0xCC2, rs1 = 0, f3 = 1)
    test(new DecodeUnit()) { dut =>
      dut.io.enq.ctrlFlow.instr.poke(raw.U)
      dut.io.deq.decodedInst.fuType.expect(FuType.ztt.ohid.U)
      dut.io.deq.decodedInst.selImm.expect(SelImm.IMM_ZTT)
      dut.io.deq.decodedInst.imm.expect(raw.U)
      dut.io.deq.decodedInst.rfWen.expect(true.B)
    }
  }

  "DecodeUnit" should "elaborate with the Ztt decode table" in {
    test(new DecodeUnit()) { dut =>
      dut.clock.step()
    }
  }

  "DecodeUnit" should "decode a Ztt instruction with the full raw immediate" in {
    val raw = ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)
    test(new DecodeUnit()) { dut =>
      dut.io.enq.ctrlFlow.instr.poke(raw.U)
      dut.io.deq.decodedInst.fuType.expect(FuType.ztt.ohid.U)
      dut.io.deq.decodedInst.selImm.expect(SelImm.IMM_ZTT)
      dut.io.deq.decodedInst.imm.expect(raw.U)
      dut.io.deq.decodedInst.rfWen.expect(true.B)
    }
  }

  "DecodeUnit" should "not advertise a GPR write for a matrix destination" in {
    val raw = ZttDecode.byName("madd.ew").value | (BigInt(3) << 7)
    test(new DecodeUnit()) { dut =>
      dut.io.enq.ctrlFlow.instr.poke(raw.U)
      dut.io.deq.decodedInst.fuType.expect(FuType.ztt.ohid.U)
      dut.io.deq.decodedInst.imm.expect(raw.U)
      dut.io.deq.decodedInst.rfWen.expect(false.B)
    }
  }

  private def csrRaw(rd: Int, addr: Int, rs1: Int, f3: Int): BigInt =
    (BigInt(addr) << 20) | (BigInt(rs1) << 15) | (BigInt(f3) << 12) | (BigInt(rd) << 7) | 0x73

  private def issueRawTimed(dut: ZttFU, raw: BigInt, rs1: BigInt = 0, rs2: BigInt = 0): (BigInt, Boolean, Int) = {
    dut.io.in.valid.poke(true.B)
    dut.io.out.ready.poke(true.B)
    dut.io.flush.valid.poke(false.B)
    dut.io.in.bits.ctrl.rfWen.get.poke(true.B)
    dut.io.in.bits.data.src(0).poke(rs1.U)
    dut.io.in.bits.data.src(1).poke(rs2.U)
    dut.io.in.bits.data.imm.poke(raw.U)
    while (!dut.io.in.ready.peek().litToBoolean) {
      dut.clock.step()
    }
    dut.clock.step()
    dut.io.in.valid.poke(false.B)
    var guard = 0
    var cycles = 1
    while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
      dut.clock.step()
      guard += 1
      cycles += 1
    }
    assert(dut.io.out.valid.peek().litToBoolean, "ZttFU did not produce a result")
    val data = dut.io.out.bits.res.data.peek().litValue
    val wen = dut.io.out.bits.ctrl.rfWen.get.peek().litToBoolean
    dut.clock.step()
    (data, wen, cycles)
  }

  private def issueRaw(dut: ZttFU, raw: BigInt, rs1: BigInt = 0, rs2: BigInt = 0): (BigInt, Boolean) = {
    val (data, wen, _) = issueRawTimed(dut, raw, rs1, rs2)
    (data, wen)
  }

  "ZttFU" should "keep M datatype state across instructions" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      val (status, wen) = issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      assert(status == 1 && wen, s"acquire status=$status wen=$wen")
      val (_, setWen) = issueRaw(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.fp32)
      assert(!setWen, "msettyp unexpectedly wrote GPR")
      val (typ, getWen) = issueRaw(dut, ZttDecode.byName("mgettyp").value | (BigInt(2) << 7))
      assert(typ == ZttType.fp32 && getWen, s"mgettyp typ=$typ wen=$getWen")
    }
  }

  "ZttFU" should "move a 32-bit scalar through an M register" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      val (_, writeWen) = issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = 0x12345678L)
      assert(!writeWen, "mmove32.m.x should not write GPR")
      val (data, readWen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7))
      assert(readWen, "mmove32.x.m should write GPR")
      assert(data == 0x12345678L, s"mmove32 roundtrip data=${data.toString(16)}")
    }
  }

  "ZttFU" should "read and write a Ztt CSR through CSR instructions" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      val (old, wen) = issueRaw(dut, csrRaw(rd = 1, addr = 0xCC2, rs1 = 0, f3 = 1), rs1 = ZttType.fp32)
      assert(old == 0 && wen, s"csrrw old=$old wen=$wen")
      val (typ, readWen) = issueRaw(dut, csrRaw(rd = 2, addr = 0xCC2, rs1 = 0, f3 = 2))
      assert(typ == ZttType.fp32 && readWen, s"csrrs typ=$typ wen=$readWen")
    }
  }

  "ZttFU" should "add two M registers with madd.ew" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      for (m <- 0 to 2) {
        issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(m) << 7), rs1 = ZttType.int32)
      }
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = 0x10L)
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value | (BigInt(1) << 7), rs1 = 0, rs2 = 0x20L)
      val (_, addWen) = issueRaw(dut, ZttDecode.byName("madd.ew").value | (BigInt(2) << 7) | (BigInt(1) << 20))
      assert(!addWen, "madd.ew should not write GPR")
      val (sum, readWen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15))
      assert(readWen, "madd result read should write GPR")
      assert(sum == 0x30L, s"madd result=${sum.toString(16)}")
    }
  }

  "ZttFU" should "report FU-level issue latency" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      val (_, _, acquire) = issueRawTimed(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      val (_, _, set) = issueRawTimed(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.int32)
      val (_, _, get) = issueRawTimed(dut, ZttDecode.byName("mgettyp").value | (BigInt(2) << 7))
      val (_, _, moveIn) = issueRawTimed(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = 0x10L)
      val (_, _, moveOut) = issueRawTimed(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7))
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(1) << 7), rs1 = ZttType.int32)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.int32)
      val (_, _, add) = issueRawTimed(dut, ZttDecode.byName("madd.ew").value | (BigInt(2) << 7) | (BigInt(1) << 20))
      issueRaw(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.fp32)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.fp32)
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = 0x3f800000L)
      val (_, _, exp2) = issueRawTimed(dut, ZttDecode.byName("mexp2.ew").value | (BigInt(2) << 7))
      println(s"[ztt-fu-bench] acquire=$acquire msettyp=$set mgettyp=$get " +
        s"mmove_in=$moveIn mmove_out=$moveOut madd=$add mexp2=$exp2")
    }
  }

  "ZttFU" should "produce an mexp2 result in M" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      issueRaw(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.fp32)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(2) << 7), rs1 = ZttType.fp32)
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = 0x3f800000L)
      issueRaw(dut, ZttDecode.byName("mexp2.ew").value | (BigInt(2) << 7))
      val (data, readWen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15))
      assert(readWen, "mexp2 result read should write GPR")
      assert(data == 0x40000000L, s"mexp2(1.0)=${data.toString(16)}")
    }
  }

  "ZttFU" should "support CSR immediate/bit-clear forms and reject read-only writes" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      val (_, _) = issueRaw(dut, csrRaw(rd = 1, addr = 0xCC4, rs1 = 0x1f, f3 = 5))
      val (flags, flagsWen) = issueRaw(dut, csrRaw(rd = 2, addr = 0xCC4, rs1 = 0, f3 = 2))
      assert(flags == 0x1f && flagsWen, s"csrrwi/csrrs flags=$flags wen=$flagsWen")
      issueRaw(dut, csrRaw(rd = 3, addr = 0xCC2, rs1 = 0, f3 = 1), rs1 = ZttType.fp32)
      val (oldType, _) = issueRaw(dut, csrRaw(rd = 4, addr = 0xCC2, rs1 = 0, f3 = 3), rs1 = 0x100)
      assert(oldType == ZttType.fp32, s"csrrc old type=${oldType.toString(16)}")
      val (newType, _) = issueRaw(dut, csrRaw(rd = 5, addr = 0xCC2, rs1 = 0, f3 = 2))
      assert(newType == (ZttType.fp32 & ~BigInt(0x100)), s"csrrc new type=${newType.toString(16)}")
      issueRaw(dut, csrRaw(rd = 6, addr = 0xCC3, rs1 = 0, f3 = 1), rs1 = 1)
      assert(dut.io.out.bits.ctrl.exceptionVec.get(ExceptionNO.illegalInstr).peek().litToBoolean,
        "write to read-only ameown should be illegal")
    }
  }

  "ZttFU" should "store and load a square through its verification memory" in {
    val localCfg = FuConfig.ZttCfg.copy(name = "zttLocalMem", zttLocalMem = true, zttExternalMemPort = false)
    test(new ZttFU(localCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      issueRaw(dut, ZttDecode.byName("msettyp").value, rs1 = ZttType.int32)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(1) << 7), rs1 = ZttType.int32)
      issueRaw(dut, ZttDecode.byName("mmove32.m.x").value, rs1 = 0, rs2 = 0x12345678L)
      issueRaw(dut, ZttDecode.byName("mss.rm").value, rs1 = 0)
      issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(1) << 7), rs1 = ZttType.int32)
      issueRaw(dut, ZttDecode.byName("mls.rm").value | (BigInt(1) << 7), rs1 = 0)
      val (data, readWen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(1) << 15))
      assert(readWen, "memory load result read should write GPR")
      assert(data == 0x12345678L, s"memory roundtrip data=${data.toString(16)}")
    }
  }

  "ZttFU" should "execute a 2D matrix multiply accumulate" in {
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      issueRaw(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))
      for (m <- 0 to 2) {
        issueRaw(dut, ZttDecode.byName("msettyp").value | (BigInt(m) << 7), rs1 = ZttType.int32)
      }
      issueRaw(dut, ZttDecode.byName("asettyp").value, rs1 = ZttType.int32)
      for (m <- 0 to 1; pos <- 0 until 16) {
        issueRaw(dut, ZttDecode.byName("mmove32.m.x").value | (BigInt(m) << 7), rs1 = pos, rs2 = 1L)
      }
      issueRaw(dut, ZttDecode.byName("mmulacc.2d").value | (BigInt(1) << 20))
      issueRaw(dut, ZttDecode.byName("mmov.m.a").value | (BigInt(2) << 7))
      val (data, readWen) = issueRaw(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15))
      assert(readWen, "2D result read should write GPR")
      assert(data == 4L, s"2D GEMM result=${data.toString(16)}")
    }
  }

  "ZttXSDecoder" should "map all 138 encodings to FuType.ztt and IMM_ZTT" in {
    val table = ZttXSDecoder.zttTable
    assert(table.length == 138, s"expected 138 entries, got ${table.length}")
    table.foreach { case (_, fields) =>
      assert(fields(3).value == FuType.ztt.ohid, "entry is not FuType.ztt")
      assert(fields(14).value == SelImm.IMM_ZTT.litValue, "entry does not use IMM_ZTT")
    }
  }

  "ZttFU" should "execute ame.acquire from a raw Ztt instruction" in {
    val raw = ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)
    test(new ZttFU(FuConfig.ZttCfg)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.in.bits.ctrl.rfWen.get.poke(true.B)
      dut.io.in.bits.data.src(0).poke(0.U)
      dut.io.in.bits.data.src(1).poke(0.U)
      dut.io.in.bits.data.imm.poke(raw.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)
      var guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        dut.clock.step()
        guard += 1
      }
      assert(dut.io.out.valid.peek().litToBoolean, "ZttFU did not produce a result")
      dut.io.out.bits.res.data.expect(1.U)
      dut.io.out.bits.ctrl.rfWen.get.expect(true.B)
    }
  }
}
