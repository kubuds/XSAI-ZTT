package xiangshan

import chisel3._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.BackendParams
import xiangshan.backend.fu.FuType
import xiangshan.backend.rob.{ExceptionGen, RobExceptionInfo}

class ZttRobExceptionHarness(params: BackendParams)(implicit p: Parameters) extends Module {
  val io = IO(new Bundle {
    val wbValid = Input(Bool())
    val pageFault = Input(Bool())
    val outValid = Output(Bool())
    val outPageFault = Output(Bool())
  })

  val gen = Module(new ExceptionGen(params))
  gen.io.redirect.valid := false.B
  gen.io.redirect.bits := 0.U.asTypeOf(new Redirect)
  gen.io.flush := false.B
  gen.io.enq.foreach { e =>
    e.valid := false.B
    e.bits := 0.U.asTypeOf(new RobExceptionInfo)
  }
  gen.io.wb.foreach { wb =>
    wb.valid := false.B
    wb.bits := 0.U.asTypeOf(new RobExceptionInfo)
  }

  val wbParams = params.allExuParams.filter(_.exceptionOut.nonEmpty)
  val zttWbIdx = wbParams.indexWhere(_.fuConfigs.exists(_.fuType == FuType.ztt))
  require(zttWbIdx >= 0, "Ztt FU not found in ExceptionGen writeback inputs")
  gen.io.wb(zttWbIdx).valid := io.wbValid
  gen.io.wb(zttWbIdx).bits.hasException := io.pageFault
  gen.io.wb(zttWbIdx).bits.exceptionVec(ExceptionNO.loadPageFault) := io.pageFault

  io.outValid := gen.io.out.valid
  io.outPageFault := gen.io.out.bits.exceptionVec(ExceptionNO.loadPageFault)
}

class ZttRobExceptionTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "ExceptionGen" should "accept a Ztt exception writeback" in {
    val params = p(XSCoreParamsKey).backendParams
    test(new ZttRobExceptionHarness(params)(p)) { dut =>
      dut.io.wbValid.poke(false.B)
      dut.io.pageFault.poke(false.B)
      dut.clock.step()

      dut.io.pageFault.poke(true.B)
      dut.io.wbValid.poke(true.B)
      dut.clock.step()
      dut.io.wbValid.poke(false.B)

      var guard = 0
      while (!dut.io.outValid.peek().litToBoolean && guard < 10) {
        dut.clock.step()
        guard += 1
      }
      assert(dut.io.outValid.peek().litToBoolean, "Ztt exception did not reach ExceptionGen output")
      assert(dut.io.outPageFault.peek().litToBoolean,
        "load page fault bit was lost in the Ztt writeback group")
    }
  }
}
