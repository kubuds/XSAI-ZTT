// Copyright (c) 2026 Futaba KUBUDS
//
// XiangShan is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
//          http://license.coscl.org.cn/MulanPSL2
//
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND,
// EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT,
// MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
//
// See the Mulan PSL v2 for more details.

package ztt

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class ZttStateTest extends AnyFlatSpec with ChiselScalatestTester {
  behavior of "ZttState"

  private val M = 512
  private val A = 512

  private def pattern(seed: Int): BigInt = {
    val base = BigInt("0123456789abcdef", 16)
    base ^ (BigInt(seed) << 64) ^ (BigInt(seed) * BigInt("1111111111111111", 16))
  }

  private def init(dut: ZttState): Unit = {
    dut.io.msNonOff.poke(false.B)
    dut.io.cmd.poke(0.U)
    dut.io.idx.poke(0.U)
    dut.io.xdata.poke(0.U)
    dut.io.csrAddr.poke(0.U)
    dut.io.csrRen.poke(false.B)
    dut.io.csrWen.poke(false.B)
    dut.io.csrWdata.poke(0.U)
    dut.io.dbgMWe.poke(false.B)
    dut.io.dbgMAddr.poke(0.U)
    dut.io.dbgMData.poke(0.U)
    dut.io.dbgMReadAddr.poke(0.U)
    dut.io.dbgAccWe.poke(false.B)
    dut.io.dbgAccAddr.poke(0.U)
    dut.io.dbgAccData.poke(0.U)
    dut.io.dbgAccReadAddr.poke(0.U)
    dut.io.dbgMdReadAddr.poke(0.U)
    dut.io.dbgAdReadAddr.poke(0.U)
    dut.io.mReadAddr0.poke(0.U)
    dut.io.mReadAddr1.poke(0.U)
    dut.io.mReadAddr2.poke(0.U)
    dut.io.mReadAddr3.poke(0.U)
    dut.io.mReadAddr4.poke(0.U)
    dut.io.mReadAddr5.poke(0.U)
    dut.io.mdReadAddr0.poke(0.U)
    dut.io.mdReadAddr1.poke(0.U)
    dut.io.mdReadAddr2.poke(0.U)
    dut.io.mdReadAddr3.poke(0.U)
    dut.io.mdReadAddr4.poke(0.U)
    dut.io.mdReadAddr5.poke(0.U)
    dut.io.mdReadAddr6.poke(0.U)
    dut.io.mWriteEn.poke(false.B)
    dut.io.mWriteAddr.poke(0.U)
    dut.io.mWriteData.poke(0.U)
    dut.io.mWriteEn1.poke(false.B)
    dut.io.mWriteAddr1.poke(0.U)
    dut.io.mWriteData1.poke(0.U)
    dut.io.accReadAddr.poke(0.U)
    dut.io.accWriteEn.poke(false.B)
    dut.io.accWriteAddr.poke(0.U)
    dut.io.accWriteData.poke(0.U)
    dut.io.unSet.poke(false.B)
    dut.clock.step()
  }

  private def acquire(dut: ZttState, desc: BigInt = 0): Unit = {
    dut.io.msNonOff.poke(true.B)
    dut.io.cmd.poke(ZttState.cmdAcquire)
    dut.io.idx.poke(0.U)
    dut.io.xdata.poke(desc.U)
    dut.clock.step()
    dut.io.cmd.poke(0.U)
  }

  private def release(dut: ZttState): Unit = {
    dut.io.cmd.poke(ZttState.cmdRelease)
    dut.clock.step()
    dut.io.cmd.poke(0.U)
  }

  private def setType(dut: ZttState, idx: Int, typ: BigInt): Unit = {
    dut.io.msNonOff.poke(true.B)
    dut.io.cmd.poke(ZttState.cmdMsettyp)
    dut.io.idx.poke(idx.U)
    dut.io.xdata.poke(typ.U)
    dut.clock.step()
    dut.io.cmd.poke(0.U)
  }

  "reset and privilege gates" should "expose zero state and reject commands with MS off" in {
    test(new ZttState) { dut =>
      init(dut)
      dut.io.owned.expect(false.B)
      dut.io.un.expect(false.B)
      dut.io.dbgMReadData.expect(0.U)
      dut.io.dbgMdReadData.expect(0.U)

      // MS is Off: a command and an acquire are both illegal.
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.msNonOff.poke(false.B)
      dut.io.illegal.expect(true.B)
      dut.io.cmd.poke(0.U)
    }
  }

  "ame.acquire" should "validate its descriptor and bind initial state" in {
    test(new ZttState) { dut =>
      init(dut)
      dut.io.msNonOff.poke(true.B)

      // A new grant binds zero state and returns GRANTED|SUCCESS.
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.xdata.poke(0.U)
      dut.io.rdata.expect(1.U)
      dut.io.msInit.expect(true.B)
      dut.clock.step()
      dut.io.owned.expect(true.B)
      dut.io.cmd.poke(0.U)
      dut.io.dbgMReadData.expect(0.U)

      // Reset a register via the temporary debug port, then acquire again.
      // The already-owner path must preserve state and not reinitialize it.
      dut.io.dbgMWe.poke(true.B)
      dut.io.dbgMAddr.poke(0.U)
      dut.io.dbgMData.poke(pattern(1).U(M.W))
      dut.clock.step()
      dut.io.dbgMWe.poke(false.B)
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.msInit.expect(false.B)
      dut.io.rdata.expect(1.U)
      dut.clock.step()
      dut.io.cmd.poke(0.U)
      dut.io.dbgMReadData.expect(pattern(1).U(M.W))

      // Reserved descriptor bits and an undefined wait mode are BAD_DESC.
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.xdata.poke((BigInt(1) << 6).U)
      dut.io.rdata.expect(8.U)
      dut.io.cmd.poke(ZttState.cmdAcquire)
      dut.io.xdata.poke((BigInt(3) | (BigInt(1) << 4)).U)
      dut.io.rdata.expect(8.U)
      dut.io.cmd.poke(0.U)

      // Release unbinds and clears, and a later new grant starts from zero.
      dut.io.cmd.poke(ZttState.cmdRelease)
      dut.io.msInit.expect(true.B)
      dut.clock.step()
      dut.io.cmd.poke(0.U)
      dut.io.owned.expect(false.B)
      dut.io.dbgMReadData.expect(0.U)
      acquire(dut)
      dut.io.owned.expect(true.B)
      dut.io.dbgMReadData.expect(0.U)
    }
  }

  "msettyp" should "write supported descriptors, clear data, and set UN on unsupported types" in {
    test(new ZttState) { dut =>
      init(dut)
      acquire(dut)

      // Put a non-zero bit pattern in M0, then set its type.  msettyp must
      // perform a raw-bit clear of the register before the debug read.
      dut.io.dbgMWe.poke(true.B)
      dut.io.dbgMAddr.poke(0.U)
      dut.io.dbgMData.poke(pattern(2).U(M.W))
      dut.clock.step()
      dut.io.dbgMWe.poke(false.B)
      setType(dut, 0, ZttType.int32)
      dut.io.dbgMdReadData.expect(ZttType.int32.U)
      dut.io.dbgMReadData.expect(0.U)

      // Unsupported int64 descriptor: UN=1, Md and M must be unchanged.
      dut.io.dbgMWe.poke(true.B)
      dut.io.dbgMAddr.poke(0.U)
      dut.io.dbgMData.poke(pattern(3).U(M.W))
      dut.clock.step()
      dut.io.dbgMWe.poke(false.B)
      setType(dut, 0, ZttType.int64)
      dut.io.un.expect(true.B)
      dut.io.dbgMdReadData.expect(ZttType.int32.U)
      dut.io.dbgMReadData.expect(pattern(3).U(M.W))

      // UN is sticky until amestatus.UN is cleared by a CSR write.
      dut.io.csrAddr.poke(ZttState.csrAmestatus)
      dut.io.csrRen.poke(true.B)
      dut.io.csrRdata.expect(1.U)
      dut.io.csrRen.poke(false.B)
      dut.io.csrWen.poke(true.B)
      dut.io.csrWdata.poke(0.U)
      dut.clock.step()
      dut.io.csrWen.poke(false.B)
      dut.io.un.expect(false.B)
    }
  }

  "mzero and CSR rules" should "require ownership and preserve read-only capability CSRs" in {
    test(new ZttState) { dut =>
      init(dut)
      dut.io.msNonOff.poke(true.B)

      // Capability reads and ameown are legal before acquisition.
      dut.io.csrAddr.poke(ZttState.csrAmenlen)
      dut.io.csrRen.poke(true.B)
      dut.io.csrRdata.expect(4.U)
      dut.io.csrRen.poke(false.B)
      dut.io.csrAddr.poke(ZttState.csrAmeown)
      dut.io.csrRen.poke(true.B)
      dut.io.csrRdata.expect(0.U)
      dut.io.csrRen.poke(false.B)

      // Without ownership, msettyp and context-CSR access are illegal.
      dut.io.cmd.poke(ZttState.cmdMsettyp)
      dut.io.idx.poke(0.U)
      dut.io.xdata.poke(ZttType.int32.U)
      dut.io.illegal.expect(true.B)
      dut.io.cmd.poke(0.U)
      dut.io.csrAddr.poke(ZttState.csrAmestype)
      dut.io.csrRen.poke(true.B)
      dut.io.illegal.expect(true.B)
      dut.io.csrRen.poke(false.B)

      acquire(dut)
      setType(dut, 0, ZttType.int32)
      dut.io.dbgMWe.poke(true.B)
      dut.io.dbgMAddr.poke(0.U)
      dut.io.dbgMData.poke(pattern(4).U(M.W))
      dut.clock.step()
      dut.io.dbgMWe.poke(false.B)

      dut.io.cmd.poke(ZttState.cmdMzeroM)
      dut.io.idx.poke(0.U)
      dut.clock.step()
      dut.io.cmd.poke(0.U)
      dut.io.dbgMReadData.expect(0.U)

      // A zero descriptor means uninitialized; mzero leaves it unsupported.
      setType(dut, 0, 0)
      dut.io.dbgMdReadData.expect(0.U)
      dut.io.cmd.poke(ZttState.cmdMzeroM)
      dut.io.idx.poke(0.U)
      dut.clock.step()
      dut.io.cmd.poke(0.U)
      dut.io.un.expect(true.B)

      // Writable context CSRs are readable/writable only while owned.
      dut.io.csrWen.poke(true.B)
      dut.io.csrAddr.poke(ZttState.csrAmestype)
      dut.io.csrWdata.poke(BigInt("08000020", 16).U)
      dut.clock.step()
      dut.io.csrWen.poke(false.B)
      dut.io.csrAddr.poke(ZttState.csrAmestype)
      dut.io.csrRen.poke(true.B)
      dut.io.csrRdata.expect(BigInt("08000020", 16).U)
      dut.io.csrRen.poke(false.B)

      // Read-only CSRs reject writes.
      dut.io.csrWen.poke(true.B)
      dut.io.csrAddr.poke(ZttState.csrAmenlen)
      dut.io.csrWdata.poke(7.U)
      dut.io.illegal.expect(true.B)
      dut.io.csrWen.poke(false.B)
      dut.io.csrAddr.poke(ZttState.csrAmeown)
      dut.io.csrWen.poke(true.B)
      dut.io.illegal.expect(true.B)
      dut.io.csrWen.poke(false.B)
    }
  }
}
