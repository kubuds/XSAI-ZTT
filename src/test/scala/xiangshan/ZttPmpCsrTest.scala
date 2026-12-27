package xiangshan

import chisel3._
import chisel3.util._
import chiseltest._
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import system.SoCParamsKey
import freechips.rocketchip.rocket.CSRs
import xiangshan.backend.fu.{PMP, PMPChecker}

class ZttPmpCsrHarness(implicit p: Parameters) extends Module {
  private val addrBits = p(SoCParamsKey).PAddrBits
  val io = IO(new Bundle {
    val csrValid = Input(Bool())
    val csrAddr = Input(UInt(12.W))
    val csrData = Input(UInt(64.W))
    val reqValid = Input(Bool())
    val reqAddr = Input(UInt(addrBits.W))
    val ldDeny = Output(Bool())
  })

  val pmp = Module(new PMP())
  pmp.io.distribute_csr.w.valid := io.csrValid
  pmp.io.distribute_csr.w.bits.addr := io.csrAddr
  pmp.io.distribute_csr.w.bits.data := io.csrData

  val checker = Module(new PMPChecker(lgMaxSize = 3, sameCycle = true))
  checker.io.check_env.keyIDen := false.B
  checker.io.check_env.cmode := false.B
  checker.io.check_env.mode := 3.U
  checker.io.check_env.debug := false.B
  checker.io.check_env.pmp := pmp.io.pmp
  checker.io.check_env.pma := pmp.io.pma
  checker.io.req.valid := io.reqValid
  checker.io.req.bits.apply(io.reqAddr)
  io.ldDeny := checker.io.resp.ld
}

class ZttPmpCsrTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })

  "PMP CSR state" should "deny a locked M-mode entry programmed through CSRs" in {
    test(new ZttPmpCsrHarness) { dut =>
      dut.io.csrValid.poke(false.B)
      dut.io.reqValid.poke(false.B)

      // First set A=NAPOT without locking so the pmpaddr write can compute
      // the NAPOT mask, then lock the no-permission entry.
      dut.io.csrAddr.poke(CSRs.pmpcfg0.U)
      dut.io.csrData.poke(0x18.U)
      dut.io.csrValid.poke(true.B)
      dut.clock.step()
      dut.io.csrAddr.poke(CSRs.pmpaddr0.U)
      dut.io.csrData.poke(((BigInt(1) << 46) - 1).U)
      dut.io.csrValid.poke(true.B)
      dut.clock.step()
      dut.io.csrAddr.poke(CSRs.pmpcfg0.U)
      dut.io.csrData.poke(0x98.U)
      dut.io.csrValid.poke(true.B)
      dut.clock.step()
      dut.io.csrValid.poke(false.B)
      // The PMP distributed CSR write is registered, so let it take effect.
      dut.clock.step()

      dut.io.reqAddr.poke(0x1000.U)
      dut.io.reqValid.poke(true.B)
      dut.io.ldDeny.expect(true.B)
      dut.io.reqValid.poke(false.B)
    }
  }
}
