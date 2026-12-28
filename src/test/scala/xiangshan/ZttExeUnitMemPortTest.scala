package xiangshan

import chisel3._
import chiseltest._
import freechips.rocketchip.diplomacy.LazyModule
import org.chipsalliance.cde.config.Parameters
import org.scalatest.flatspec.AnyFlatSpec
import top.ZttConfig
import xiangshan.backend.datapath.RdConfig._
import xiangshan.backend.datapath.WbConfig._
import xiangshan.backend.exu.{ExeUnit, ExeUnitImp, ExeUnitParams}
import xiangshan.backend.fu.FuConfig._
import xiangshan.backend.fu.FuType
import xiangshan.backend.issue.{IntScheduler, SchedulerType}
import ztt.ZttDecode

class ZttExeUnitMemPortTest extends AnyFlatSpec with ChiselScalatestTester {
  private val zttConfig = new ZttConfig(1)
  implicit val p: Parameters = zttConfig.alterPartial({
    case XSCoreParamsKey => zttConfig(XSTileKey).head
  })
  implicit val schdType: SchedulerType = IntScheduler()

  "Ztt ExeUnit" should "route 1r memory requests to an external port" in {
    val zttMemCfg = ZttCfg.copy(name = "zttExtMem", zttExternalMemPort = true)
    val params = ExeUnitParams(
      "ZTT0",
      Seq(zttMemCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    def issueNoMem(dut: ExeUnitImp, raw: BigInt, rs1: BigInt = 0, rs2: BigInt = 0): (BigInt, Boolean) = {
      dut.io.in.valid.poke(true.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(rs1.U)
      dut.io.in.bits.src(1).poke(rs2.U)
      dut.io.in.bits.imm.poke(raw.U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)
      var guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 100) {
        dut.clock.step()
        guard += 1
      }
      assert(dut.io.out.valid.peek().litToBoolean, "Ztt ExeUnit did not complete")
      val data = dut.io.out.bits.data(0).peek().litValue
      val wen = dut.io.out.bits.intWen.get.peek().litToBoolean
      dut.clock.step()
      (data, wen)
    }

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.zttMem.get.reqReady.poke(false.B)
      dut.io.zttMem.get.rdata.poke(0.U)
      dut.io.zttMem.get.reqPageFault.poke(false.B)
      dut.io.zttMem.get.reqAccessFault.poke(false.B)
      dut.io.zttMem.get.reqGuestPageFault.poke(false.B)
      issueNoMem(dut, ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7))

      // mls.1r md=2, rs1=0: 16 whole-register beats from address 0.
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("mls.1r").value | (BigInt(2) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)

      var beats = 0
      var guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 400) {
        if (dut.io.zttMem.get.reqValid.peek().litToBoolean) {
          assert(!dut.io.zttMem.get.reqWrite.peek().litToBoolean, "mls.1r issued a write")
          assert(dut.io.zttMem.get.reqAddr.peek().litValue == BigInt(beats * 4),
            s"mls.1r beat $beats addr=${dut.io.zttMem.get.reqAddr.peek().litValue}")
          dut.io.zttMem.get.reqReady.poke(true.B)
          dut.io.zttMem.get.rdata.poke((BigInt("1000", 16) + beats).U)
          beats += 1
        } else {
          dut.io.zttMem.get.reqReady.poke(false.B)
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.zttMem.get.reqReady.poke(false.B)
      assert(dut.io.out.valid.peek().litToBoolean, "Ztt ExeUnit memory load did not complete")
      assert(beats == 16, s"expected 16 memory beats, got $beats")
      dut.clock.step()

      for ((pos, expected) <- Seq(0 -> BigInt("1000", 16), 15 -> BigInt("100f", 16))) {
        val (value, wen) = issueNoMem(dut, ZttDecode.byName("mmove32.x.m").value | (BigInt(3) << 7) | (BigInt(2) << 15), rs1 = pos)
        assert(wen, "1r result read should write GPR")
        assert(value == expected, s"external memory pos=$pos got=${value.toString(16)} expected=${expected.toString(16)}")
      }
    }
  }
  "Ztt ExeUnit" should "propagate a memory page fault to the exception vector" in {
    val zttMemCfg = ZttCfg.copy(name = "zttExtMem", zttExternalMemPort = true)
    val params = ExeUnitParams(
      "ZTT0",
      Seq(zttMemCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.zttMem.get.reqReady.poke(false.B)
      dut.io.zttMem.get.rdata.poke(0.U)
      dut.io.zttMem.get.reqPageFault.poke(false.B)
      dut.io.zttMem.get.reqAccessFault.poke(false.B)
      dut.io.zttMem.get.reqGuestPageFault.poke(false.B)

      // ame.acquire
      dut.io.in.valid.poke(true.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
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

      // mls.1r md=2, rs1=0; fault on the first beat.
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("mls.1r").value | (BigInt(2) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)

      var beats = 0
      guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        if (dut.io.zttMem.get.reqValid.peek().litToBoolean) {
          assert(beats == 0, "faulted load issued more than one memory beat")
          dut.io.zttMem.get.reqReady.poke(true.B)
          dut.io.zttMem.get.reqPageFault.poke(true.B)
          beats += 1
        } else {
          dut.io.zttMem.get.reqReady.poke(false.B)
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.zttMem.get.reqReady.poke(false.B)
      assert(dut.io.out.valid.peek().litToBoolean, "faulted load did not complete")
      assert(dut.io.out.bits.exceptionVec.get(ExceptionNO.loadPageFault).peek().litToBoolean,
        "load page fault was not set on the exception vector")
      assert(!dut.io.out.bits.exceptionVec.get(ExceptionNO.loadAccessFault).peek().litToBoolean,
        "load access fault was unexpectedly set")
      dut.clock.step()
    }
  }

  "Ztt ExeUnit" should "propagate a guest page fault to the exception vector" in {
    val zttMemCfg = ZttCfg.copy(name = "zttExtMem", zttExternalMemPort = true)
    val params = ExeUnitParams(
      "ZTT0",
      Seq(zttMemCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.zttMem.get.reqReady.poke(false.B)
      dut.io.zttMem.get.rdata.poke(0.U)
      dut.io.zttMem.get.reqPageFault.poke(false.B)
      dut.io.zttMem.get.reqAccessFault.poke(false.B)
      dut.io.zttMem.get.reqGuestPageFault.poke(false.B)

      dut.io.in.valid.poke(true.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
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

      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("mls.1r").value | (BigInt(2) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)

      var beats = 0
      guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        if (dut.io.zttMem.get.reqValid.peek().litToBoolean) {
          assert(beats == 0, "guest-faulted load issued more than one memory beat")
          dut.io.zttMem.get.reqReady.poke(true.B)
          dut.io.zttMem.get.reqGuestPageFault.poke(true.B)
          beats += 1
        } else {
          dut.io.zttMem.get.reqReady.poke(false.B)
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.zttMem.get.reqReady.poke(false.B)
      assert(dut.io.out.valid.peek().litToBoolean, "guest-faulted load did not complete")
      assert(dut.io.out.bits.exceptionVec.get(ExceptionNO.loadGuestPageFault).peek().litToBoolean,
        "load guest page fault was not set on the exception vector")
      assert(!dut.io.out.bits.exceptionVec.get(ExceptionNO.loadPageFault).peek().litToBoolean,
        "load page fault was unexpectedly set")
      dut.clock.step()
    }
  }

  "Ztt ExeUnit" should "propagate a store access fault to the exception vector" in {
    val zttMemCfg = ZttCfg.copy(name = "zttExtMem", zttExternalMemPort = true)
    val params = ExeUnitParams(
      "ZTT0",
      Seq(zttMemCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.zttMem.get.reqReady.poke(false.B)
      dut.io.zttMem.get.rdata.poke(0.U)
      dut.io.zttMem.get.reqPageFault.poke(false.B)
      dut.io.zttMem.get.reqAccessFault.poke(false.B)
      dut.io.zttMem.get.reqGuestPageFault.poke(false.B)

      // ame.acquire
      dut.io.in.valid.poke(true.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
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

      // mls.1r md=2, rs1=0; fault on the first beat.
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("mss.1r").value | (BigInt(2) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)

      var beats = 0
      guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        if (dut.io.zttMem.get.reqValid.peek().litToBoolean) {
          assert(beats == 0, "faulted store issued more than one memory beat")
          dut.io.zttMem.get.reqReady.poke(true.B)
          dut.io.zttMem.get.reqAccessFault.poke(true.B)
          beats += 1
        } else {
          dut.io.zttMem.get.reqReady.poke(false.B)
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.zttMem.get.reqReady.poke(false.B)
      assert(dut.io.out.valid.peek().litToBoolean, "faulted load did not complete")
      assert(dut.io.out.bits.exceptionVec.get(ExceptionNO.storeAccessFault).peek().litToBoolean,
        "store access fault was not set on the exception vector")
      assert(!dut.io.out.bits.exceptionVec.get(ExceptionNO.storePageFault).peek().litToBoolean,
        "store page fault was unexpectedly set")
      dut.clock.step()
    }
  }
  "Ztt ExeUnit" should "propagate a load access fault to the exception vector" in {
    val zttMemCfg = ZttCfg.copy(name = "zttExtMem", zttExternalMemPort = true)
    val params = ExeUnitParams(
      "ZTT0",
      Seq(zttMemCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.zttMem.get.reqReady.poke(false.B)
      dut.io.zttMem.get.rdata.poke(0.U)
      dut.io.zttMem.get.reqPageFault.poke(false.B)
      dut.io.zttMem.get.reqAccessFault.poke(false.B)
      dut.io.zttMem.get.reqGuestPageFault.poke(false.B)

      // ame.acquire
      dut.io.in.valid.poke(true.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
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

      // mls.1r md=2, rs1=0; fault on the first beat.
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("mls.1r").value | (BigInt(2) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)

      var beats = 0
      guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        if (dut.io.zttMem.get.reqValid.peek().litToBoolean) {
          assert(beats == 0, "faulted load issued more than one memory beat")
          dut.io.zttMem.get.reqReady.poke(true.B)
          dut.io.zttMem.get.reqAccessFault.poke(true.B)
          beats += 1
        } else {
          dut.io.zttMem.get.reqReady.poke(false.B)
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.zttMem.get.reqReady.poke(false.B)
      assert(dut.io.out.valid.peek().litToBoolean, "faulted load did not complete")
      assert(dut.io.out.bits.exceptionVec.get(ExceptionNO.loadAccessFault).peek().litToBoolean,
        "load page fault was not set on the exception vector")
      assert(!dut.io.out.bits.exceptionVec.get(ExceptionNO.loadPageFault).peek().litToBoolean,
        "load page fault was unexpectedly set")
      dut.clock.step()
    }
  }
  "Ztt ExeUnit" should "propagate a store page fault to the exception vector" in {
    val zttMemCfg = ZttCfg.copy(name = "zttExtMem", zttExternalMemPort = true)
    val params = ExeUnitParams(
      "ZTT0",
      Seq(zttMemCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.zttMem.get.reqReady.poke(false.B)
      dut.io.zttMem.get.rdata.poke(0.U)
      dut.io.zttMem.get.reqPageFault.poke(false.B)
      dut.io.zttMem.get.reqAccessFault.poke(false.B)
      dut.io.zttMem.get.reqGuestPageFault.poke(false.B)

      // ame.acquire
      dut.io.in.valid.poke(true.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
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

      // mls.1r md=2, rs1=0; fault on the first beat.
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("mss.1r").value | (BigInt(2) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)

      var beats = 0
      guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        if (dut.io.zttMem.get.reqValid.peek().litToBoolean) {
          assert(beats == 0, "faulted load issued more than one memory beat")
          dut.io.zttMem.get.reqReady.poke(true.B)
          dut.io.zttMem.get.reqPageFault.poke(true.B)
          beats += 1
        } else {
          dut.io.zttMem.get.reqReady.poke(false.B)
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.zttMem.get.reqReady.poke(false.B)
      assert(dut.io.out.valid.peek().litToBoolean, "faulted load did not complete")
      assert(dut.io.out.bits.exceptionVec.get(ExceptionNO.storePageFault).peek().litToBoolean,
        "load page fault was not set on the exception vector")
      assert(!dut.io.out.bits.exceptionVec.get(ExceptionNO.storeAccessFault).peek().litToBoolean,
        "store access fault was unexpectedly set")
      dut.clock.step()
    }
  }
  "Ztt ExeUnit" should "propagate a store guest page fault to the exception vector" in {
    val zttMemCfg = ZttCfg.copy(name = "zttExtMem", zttExternalMemPort = true)
    val params = ExeUnitParams(
      "ZTT0",
      Seq(zttMemCfg),
      Seq(IntWB(port = 4, 1)),
      Seq(Seq(IntRD(0, 1)), Seq(IntRD(1, 1)))
    )
    params.backendParam = p(XSCoreParamsKey).backendParams
    val exu = LazyModule(new ExeUnit(params)(p))

    test(exu.module).withAnnotations(Seq(VerilatorBackendAnnotation)) { dut =>
      dut.io.in.valid.poke(false.B)
      dut.io.out.ready.poke(true.B)
      dut.io.flush.valid.poke(false.B)
      dut.io.zttMem.get.reqReady.poke(false.B)
      dut.io.zttMem.get.rdata.poke(0.U)
      dut.io.zttMem.get.reqPageFault.poke(false.B)
      dut.io.zttMem.get.reqAccessFault.poke(false.B)
      dut.io.zttMem.get.reqGuestPageFault.poke(false.B)

      // ame.acquire
      dut.io.in.valid.poke(true.B)
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("ame.acquire").value | (BigInt(1) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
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

      // mls.1r md=2, rs1=0; fault on the first beat.
      dut.io.in.bits.fuType.poke(FuType.ztt.ohid.U)
      dut.io.in.bits.fuOpType.poke(0.U)
      dut.io.in.bits.src(0).poke(0.U)
      dut.io.in.bits.src(1).poke(0.U)
      dut.io.in.bits.imm.poke((ZttDecode.byName("mss.1r").value | (BigInt(2) << 7)).U)
      dut.io.in.bits.rfWen.get.poke(true.B)
      dut.io.in.bits.pdest.poke(1.U)
      dut.io.in.valid.poke(true.B)
      while (!dut.io.in.ready.peek().litToBoolean) {
        dut.clock.step()
      }
      dut.clock.step()
      dut.io.in.valid.poke(false.B)

      var beats = 0
      guard = 0
      while (dut.io.out.valid.peek().litValue == 0 && guard < 200) {
        if (dut.io.zttMem.get.reqValid.peek().litToBoolean) {
          assert(beats == 0, "faulted load issued more than one memory beat")
          dut.io.zttMem.get.reqReady.poke(true.B)
          dut.io.zttMem.get.reqGuestPageFault.poke(true.B)
          beats += 1
        } else {
          dut.io.zttMem.get.reqReady.poke(false.B)
        }
        dut.clock.step()
        guard += 1
      }
      dut.io.zttMem.get.reqReady.poke(false.B)
      assert(dut.io.out.valid.peek().litToBoolean, "faulted load did not complete")
      assert(dut.io.out.bits.exceptionVec.get(ExceptionNO.storeGuestPageFault).peek().litToBoolean,
        "load page fault was not set on the exception vector")
      assert(!dut.io.out.bits.exceptionVec.get(ExceptionNO.storePageFault).peek().litToBoolean,
        "store page fault was unexpectedly set")
      dut.clock.step()
    }
  }
}
