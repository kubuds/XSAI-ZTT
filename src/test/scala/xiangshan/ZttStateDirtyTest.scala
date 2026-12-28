package xiangshan

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec
import _root_.ztt.ZttDecode
import _root_.ztt.ZttStateDirty

class ZttStateDirtyProbe extends Module {
  val instr = IO(Input(UInt(32.W)))
  val mayModify = IO(Output(Bool()))
  mayModify := ZttStateDirty.mayModify(instr)
}

class ZttStateDirtyTest extends AnyFlatSpec with ChiselScalatestTester {
  private def csrWord(addr: Int, f3: Int, rs1: Int, rd: Int = 0): BigInt =
    (BigInt(addr) << 20) | (BigInt(rs1) << 15) | (BigInt(f3) << 12) | (BigInt(rd) << 7) | 0x73

  "ZttStateDirty" should "exclude Ztt CSR reads and include writable writes" in {
    test(new ZttStateDirtyProbe) { dut =>
      // Reads of read-only or writable Ztt CSRs do not modify state.
      for (addr <- Seq(0xCC0, 0xCC1, 0xCC2, 0xCC3, 0x800)) {
        dut.instr.poke(csrWord(addr, 2, 0).U)
        dut.mayModify.expect(false.B)
      }
      // CSRRW/CSRRWI to writable Ztt CSRs always write.
      for (addr <- Seq(0xCC2, 0xCC4, 0xCC5, 0x800)) {
        dut.instr.poke(csrWord(addr, 1, 0).U)
        dut.mayModify.expect(true.B)
      }
      dut.instr.poke(csrWord(0xCC2, 5, 0).U)
      dut.mayModify.expect(true.B)
      // CSRRS/CSRRC are writes when the rs1 field is non-zero.
      dut.instr.poke(csrWord(0xCC2, 2, 1).U)
      dut.mayModify.expect(true.B)
      dut.instr.poke(csrWord(0xCC2, 3, 1).U)
      dut.mayModify.expect(true.B)
      // CSRRSI/CSRRCI use the zimm field in the same position.
      dut.instr.poke(csrWord(0xCC2, 6, 0).U)
      dut.mayModify.expect(false.B)
      dut.instr.poke(csrWord(0xCC2, 6, 1).U)
      dut.mayModify.expect(true.B)
      dut.instr.poke(csrWord(0xCC2, 7, 1).U)
      dut.mayModify.expect(true.B)
      // A write attempt to a read-only Ztt CSR cannot commit.
      dut.instr.poke(csrWord(0xCC0, 1, 0).U)
      dut.mayModify.expect(false.B)
    }
  }

  "ZttStateDirty" should "exclude read-only Ztt instructions" in {
    test(new ZttStateDirtyProbe) { dut =>
      val readOnlyNames = Seq(
        "ame.acquire",
        "ame.release",
        "agettyp",
        "mgettyp",
        "mss.1r",
        "mmove8.x.m",
        "mmove16.x.m",
        "mmove32.x.m",
        "mmove64.x.m"
      )
      for (name <- readOnlyNames) {
        val entry = ZttDecode.byName(name)
        dut.instr.poke(entry.value.U(32.W))
        dut.mayModify.expect(false.B)
      }
      dut.instr.poke(ZttDecode.byName("msettyp").value.U(32.W))
      dut.mayModify.expect(true.B)
    }
  }
}
