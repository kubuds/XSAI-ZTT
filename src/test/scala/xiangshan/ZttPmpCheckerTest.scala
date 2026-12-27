package xiangshan

import chisel3._
import chisel3.util._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import system.SoCParamsKey
import xiangshan.backend.fu.PMPChecker

class ZttPmpCheckerHarness(implicit p: Parameters) extends Module {
  private val addrBits = p(SoCParamsKey).PAddrBits
  val io = IO(new Bundle {
    val reqValid = Input(Bool())
    val reqAddr = Input(UInt(addrBits.W))
    val ldDeny = Output(Bool())
  })

  val checker = Module(new PMPChecker(lgMaxSize = 3, sameCycle = true))
  checker.io.check_env.keyIDen := false.B
  checker.io.check_env.cmode := false.B
  checker.io.check_env.mode := 3.U
  checker.io.check_env.debug := false.B

  checker.io.check_env.pmp.foreach { e =>
    e.cfg.l := false.B
    e.cfg.c := false.B
    e.cfg.atomic := false.B
    e.cfg.a := 0.U
    e.cfg.x := false.B
    e.cfg.w := false.B
    e.cfg.r := false.B
    e.addr := 0.U
    e.mask := 0.U
  }
  checker.io.check_env.pmp(0).cfg.l := true.B
  checker.io.check_env.pmp(0).cfg.a := 3.U
  checker.io.check_env.pmp(0).mask := Fill(addrBits, 1.U)

  checker.io.check_env.pma.foreach { e =>
    e.cfg.l := false.B
    e.cfg.c := false.B
    e.cfg.atomic := false.B
    e.cfg.a := 0.U
    e.cfg.x := false.B
    e.cfg.w := false.B
    e.cfg.r := false.B
    e.addr := 0.U
    e.mask := 0.U
  }

  checker.io.req.valid := io.reqValid
  checker.io.req.bits.apply(io.reqAddr)
  io.ldDeny := checker.io.resp.ld
}

class ZttPmpCheckerTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "PMPChecker" should "deny a locked M-mode no-permission PMP entry" in {
    test(new ZttPmpCheckerHarness) { dut =>
      dut.io.reqValid.poke(false.B)
      dut.io.reqAddr.poke(0x1000.U)
      dut.io.reqValid.poke(true.B)
      dut.io.ldDeny.expect(true.B)
    }
  }
}
