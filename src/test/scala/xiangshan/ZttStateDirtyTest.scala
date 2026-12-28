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
