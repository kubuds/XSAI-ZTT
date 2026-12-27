package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.decode.DecodeUnit
import xiangshan.backend.fu.FuType
import ztt.ZttDecode

class ZttDecodeAllTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "XSAI Ztt decode"

  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "DecodeUnit" should "route every v0.6 encoding to FuType.ztt with IMM_ZTT" in {
    test(new DecodeUnit()) { dut =>
      ZttDecode.entries.foreach { e =>
        dut.io.enq.ctrlFlow.instr.poke(e.value.U)
        dut.io.deq.decodedInst.fuType.expect(FuType.ztt.ohid.U)
        dut.io.deq.decodedInst.selImm.expect(SelImm.IMM_ZTT)
        dut.io.deq.decodedInst.imm.expect(e.value.U)
        dut.io.deq.decodedInst.waitForward.expect(true.B)
        dut.io.deq.decodedInst.blockBackward.expect(true.B)
      }
    }
  }

  "DecodeUnit" should "reject Ztt instructions when mstatus.MS is off" in {
    test(new DecodeUnit()) { dut =>
      dut.io.fromCSR.illegalInst.msIsOff.poke(true.B)
      ZttDecode.entries.take(8).foreach { e =>
        dut.io.enq.ctrlFlow.instr.poke(e.value.U)
        dut.io.deq.decodedInst.exceptionVec(ExceptionNO.illegalInstr).expect(true.B)
      }
    }
  }

  "DecodeUnit" should "route the full Ztt CSR window" in {
    val addrs = Seq(0x800, 0xCC0, 0xCC1, 0xCC2, 0xCC3, 0xCC4, 0xCC5)
    val funct3 = Seq(1, 2, 3, 5, 6, 7)
    test(new DecodeUnit()) { dut =>
      for (addr <- addrs; f3 <- funct3) {
        val raw = (BigInt(addr) << 20) | (BigInt(f3) << 12) | 0x73
        dut.io.enq.ctrlFlow.instr.poke(raw.U)
        dut.io.deq.decodedInst.fuType.expect(FuType.ztt.ohid.U)
        dut.io.deq.decodedInst.selImm.expect(SelImm.IMM_ZTT)
        dut.io.deq.decodedInst.imm.expect(raw.U)
      }
    }
  }
}
