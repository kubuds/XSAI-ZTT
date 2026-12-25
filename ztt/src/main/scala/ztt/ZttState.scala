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
import chisel3.util._

/** Ztt architectural state: M/Acc registers, Md/Ad descriptors and the seven
  * AME CSRs.  This block is independent of the XiangShan bundle hierarchy so
  * it can be unit-tested before being wired into the core.  Ownership is held
  * here; MS (mstatus.MS vsstatus.MS) is supplied by the privilege logic.
  */
class ZttState(val p: ZttParams = ZttParams()) extends Module {
  import ZttState._

  val io = IO(new Bundle {
    val msNonOff = Input(Bool())

    val cmd = Input(UInt(4.W))
    val idx = Input(UInt(5.W))
    val xdata = Input(UInt(64.W))

    val csrAddr = Input(UInt(12.W))
    val csrRen = Input(Bool())
    val csrWen = Input(Bool())
    val csrWdata = Input(UInt(64.W))
    val csrRdata = Output(UInt(64.W))

    val rdata = Output(UInt(64.W))
    val illegal = Output(Bool())
    val msInit = Output(Bool())
    val owned = Output(Bool())
    val un = Output(Bool())

    // Debug/temporary access ports.  The architectural command path never
    // uses them.  They keep the state unit testable before the execution
    // engine exists.
    val dbgMWe = Input(Bool())
    val dbgMAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMData = Input(UInt(p.mWidth.W))
    val dbgMReadAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMReadData = Output(UInt(p.mWidth.W))

    val dbgAccWe = Input(Bool())
    val dbgAccAddr = Input(UInt(p.accIdxWidth.W))
    val dbgAccData = Input(UInt(p.accWidth.W))
    val dbgAccReadAddr = Input(UInt(p.accIdxWidth.W))
    val dbgAccReadData = Output(UInt(p.accWidth.W))

    val dbgMdReadAddr = Input(UInt(p.mIdxWidth.W))
    val dbgMdReadData = Output(UInt(32.W))
    val dbgAdReadAddr = Input(UInt(p.accIdxWidth.W))
    val dbgAdReadData = Output(UInt(32.W))

    // Execution-engine read/write ports.
    val mReadAddr0 = Input(UInt(p.mIdxWidth.W))
    val mReadAddr1 = Input(UInt(p.mIdxWidth.W))
    val mReadAddr2 = Input(UInt(p.mIdxWidth.W))
    val mReadAddr3 = Input(UInt(p.mIdxWidth.W))
    val mReadAddr4 = Input(UInt(p.mIdxWidth.W))
    val mReadAddr5 = Input(UInt(p.mIdxWidth.W))
    val mReadData0 = Output(UInt(p.mWidth.W))
    val mReadData1 = Output(UInt(p.mWidth.W))
    val mReadData2 = Output(UInt(p.mWidth.W))
    val mReadData3 = Output(UInt(p.mWidth.W))
    val mReadData4 = Output(UInt(p.mWidth.W))
    val mReadData5 = Output(UInt(p.mWidth.W))
    val mdReadAddr0 = Input(UInt(p.mIdxWidth.W))
    val mdReadAddr1 = Input(UInt(p.mIdxWidth.W))
    val mdReadAddr2 = Input(UInt(p.mIdxWidth.W))
    val mdReadAddr3 = Input(UInt(p.mIdxWidth.W))
    val mdReadAddr4 = Input(UInt(p.mIdxWidth.W))
    val mdReadAddr5 = Input(UInt(p.mIdxWidth.W))
    val mdReadAddr6 = Input(UInt(p.mIdxWidth.W))
    val mdReadData0 = Output(UInt(32.W))
    val mdReadData1 = Output(UInt(32.W))
    val mdReadData2 = Output(UInt(32.W))
    val mdReadData3 = Output(UInt(32.W))
    val mdReadData4 = Output(UInt(32.W))
    val mdReadData5 = Output(UInt(32.W))
    val mdReadData6 = Output(UInt(32.W))
    val mWriteEn = Input(Bool())
    val mWriteAddr = Input(UInt(p.mIdxWidth.W))
    val mWriteData = Input(UInt(p.mWidth.W))
    val mWriteEn1 = Input(Bool())
    val mWriteAddr1 = Input(UInt(p.mIdxWidth.W))
    val mWriteData1 = Input(UInt(p.mWidth.W))
    val accReadAddr = Input(UInt(p.accIdxWidth.W))
    val accReadData = Output(UInt(p.accWidth.W))
    val adReadData = Output(UInt(32.W))
    val accWriteEn = Input(Bool())
    val accWriteAddr = Input(UInt(p.accIdxWidth.W))
    val accWriteData = Input(UInt(p.accWidth.W))
    val unSet = Input(Bool())

    val amestype = Output(UInt(32.W))
    val amefflags = Output(UInt(5.W))
    val amexsat = Output(Bool())
  })

  val mRegs = RegInit(VecInit(Seq.fill(p.numM)(0.U(p.mWidth.W))))
  val accRegs = RegInit(VecInit(Seq.fill(p.numAcc)(0.U(p.accWidth.W))))
  val mdRegs = RegInit(VecInit(Seq.fill(p.numM)(0.U(32.W))))
  val adRegs = RegInit(VecInit(Seq.fill(p.numAcc)(0.U(32.W))))

  val owned = RegInit(false.B)
  val un = RegInit(false.B)
  val amestype = RegInit(0.U(32.W))
  val amefflags = RegInit(0.U(5.W))
  val amexsat = RegInit(false.B)

  val csrIsOff = !io.msNonOff
  val isAcquire = io.cmd === cmdAcquire
  val isRelease = io.cmd === cmdRelease
  val isNop = io.cmd === cmdNop

  // ------------------------------------------------------------------
  // ame.acquire descriptor: WAIT_MODE[1:0], TIMEOUT_CLASS[5:2], reserved[63:6]
  // ------------------------------------------------------------------
  val descReservedNZ = io.xdata(63, 6) =/= 0.U
  val waitMode = io.xdata(1, 0)
  val timeoutClass = io.xdata(5, 2)
  val waitModeValid = waitMode === 0.U || waitMode === 1.U
  val timeoutValid = timeoutClass <= 3.U || timeoutClass === 15.U
  val descValid = !descReservedNZ && waitModeValid &&
    (!waitMode(0) || timeoutValid)

  val acquiredNew = isAcquire && io.msNonOff && descValid && !owned
  val alreadyOwned = isAcquire && io.msNonOff && descValid && owned
  val releaseOwner = isRelease && io.msNonOff && owned
  // A new grant binds initial architectural state.  Release unbinds the state;
  // clearing it here makes the state deterministic for the next binding.
  val resetState = acquiredNew || releaseOwner

  // ------------------------------------------------------------------
  // Datatype-management commands
  // ------------------------------------------------------------------
  val mset = io.cmd === cmdMsettyp
  val aset = io.cmd === cmdAsettyp
  val mget = io.cmd === cmdMgettyp
  val aget = io.cmd === cmdAgettyp
  val mzeroM = io.cmd === cmdMzeroM
  val mzeroA = io.cmd === cmdMzeroAcc

  val mIdxOob = io.idx >= p.numM.U
  val aIdxOob = io.idx >= p.numAcc.U

  val msetType = io.xdata(31, 0)
  val asetType = io.xdata(31, 0)
  val msetAccepted = msetType === 0.U || ZttType.isSupported(msetType)
  val asetAccepted = asetType === 0.U || ZttType.isSupported(asetType)

  val msetOk = mset && !msetType(31) && !mIdxOob && msetAccepted
  val asetOk = aset && !asetType(31) && !aIdxOob && asetAccepted

  val mzeroMType = mdRegs(io.idx(p.mIdxWidth - 1, 0))
  val mzeroAType = adRegs(io.idx(p.accIdxWidth - 1, 0))
  val mzeroMTypeOk = !mIdxOob && ZttType.isSupported(mzeroMType)
  val mzeroATypeOk = !aIdxOob && ZttType.isSupported(mzeroAType)

  val setUn = io.msNonOff && owned && (
    (mset && !msetAccepted && !mIdxOob) ||
    (aset && !asetAccepted && !aIdxOob) ||
    (mzeroM && !mIdxOob && !mzeroMTypeOk) ||
    (mzeroA && !aIdxOob && !mzeroATypeOk)
  )

  val cmdRequiresOwner =
    mset || aset || mget || aget || mzeroM || mzeroA

  // ------------------------------------------------------------------
  // CSR decode
  // ------------------------------------------------------------------
  val csrIsZtt = io.csrAddr === csrAmenlen ||
    io.csrAddr === csrAmeudsz ||
    io.csrAddr === csrAmestype ||
    io.csrAddr === csrAmeown ||
    io.csrAddr === csrAmefflags ||
    io.csrAddr === csrAmexsat ||
    io.csrAddr === csrAmestatus

  val csrIsCapability = io.csrAddr === csrAmenlen || io.csrAddr === csrAmeudsz
  val csrIsRo = csrIsCapability || io.csrAddr === csrAmeown
  val csrReadAllowed = io.msNonOff && (owned || csrIsRo)
  val csrWriteAllowed = io.msNonOff && owned && csrIsZtt && !csrIsRo

  val csrReadData = WireInit(0.U(64.W))
  when(io.csrAddr === csrAmenlen) { csrReadData := p.n.U }
  when(io.csrAddr === csrAmeudsz) { csrReadData := p.uds.U }
  when(io.csrAddr === csrAmestype) { csrReadData := amestype }
  when(io.csrAddr === csrAmeown) { csrReadData := owned }
  when(io.csrAddr === csrAmefflags) { csrReadData := amefflags }
  when(io.csrAddr === csrAmexsat) { csrReadData := amexsat }
  when(io.csrAddr === csrAmestatus) { csrReadData := un }

  // ------------------------------------------------------------------
  // Command result
  // ------------------------------------------------------------------
  val rdata = WireInit(0.U(64.W))
  val illegal = WireInit(false.B)
  val msInit = WireInit(false.B)

  when(csrIsOff) {
    when(io.csrRen || io.csrWen || isAcquire || isRelease || cmdRequiresOwner) {
      illegal := true.B
    }
  }.otherwise {
    when(io.csrRen && !csrReadAllowed) { illegal := true.B }
    when(io.csrWen && !csrWriteAllowed) { illegal := true.B }
    when(cmdRequiresOwner && !owned) { illegal := true.B }

    when(isAcquire) {
      when(!descValid) {
        rdata := (4.U << 1) // BAD_DESC, SUCCESS=0
      }.otherwise {
        rdata := 1.U // GRANTED, SUCCESS=1
        when(!owned) { msInit := true.B }
      }
    }
    when(isRelease) {
      when(owned) { msInit := true.B }
    }
    when(mget && owned && !mIdxOob) {
      rdata := mdRegs(io.idx(p.mIdxWidth - 1, 0))
    }
    when(aget && owned && !aIdxOob) {
      rdata := adRegs(io.idx(p.accIdxWidth - 1, 0))
    }
  }

  // Out-of-range indices are illegal and do not change state or UN.
  when(io.msNonOff && owned) {
    when((mset || mget) && mIdxOob) { illegal := true.B }
    when((aset || aget || mzeroA) && aIdxOob) { illegal := true.B }
    when(mzeroM && mIdxOob) { illegal := true.B }
  }

  // ------------------------------------------------------------------
  // State update
  // ------------------------------------------------------------------
  when(resetState) {
    mRegs.foreach(_ := 0.U)
    accRegs.foreach(_ := 0.U)
    mdRegs.foreach(_ := 0.U)
    adRegs.foreach(_ := 0.U)
    un := false.B
    amestype := 0.U
    amefflags := 0.U
    amexsat := false.B
  }.otherwise {
    when(io.msNonOff && owned) {
      when(msetOk) {
        mdRegs(io.idx(p.mIdxWidth - 1, 0)) := msetType
        mRegs(io.idx(p.mIdxWidth - 1, 0)) := 0.U
      }
      when(asetOk) {
        adRegs(io.idx(p.accIdxWidth - 1, 0)) := asetType
        accRegs(io.idx(p.accIdxWidth - 1, 0)) := 0.U
      }
      when(mzeroM && mzeroMTypeOk) {
        mRegs(io.idx(p.mIdxWidth - 1, 0)) := 0.U
      }
      when(mzeroA && mzeroATypeOk) {
        accRegs(io.idx(p.accIdxWidth - 1, 0)) := 0.U
      }

      when(io.csrWen && csrIsZtt && !csrIsRo) {
        switch(io.csrAddr) {
          is(csrAmestype) { amestype := io.csrWdata(31, 0) }
          is(csrAmefflags) { amefflags := io.csrWdata(4, 0) }
          is(csrAmexsat) { amexsat := io.csrWdata(0) }
          is(csrAmestatus) { un := io.csrWdata(0) }
        }
      }
    }

    when(io.msNonOff && owned && io.mWriteEn) { mRegs(io.mWriteAddr) := io.mWriteData }
    when(io.msNonOff && owned && io.mWriteEn1) { mRegs(io.mWriteAddr1) := io.mWriteData1 }
    when(io.msNonOff && owned && io.accWriteEn) { accRegs(io.accWriteAddr) := io.accWriteData }
    when(setUn || (io.msNonOff && owned && io.unSet)) { un := true.B }

    // Debug-only writes.  The core integration will tie these ports off.
    when(io.dbgMWe) { mRegs(io.dbgMAddr) := io.dbgMData }
    when(io.dbgAccWe) { accRegs(io.dbgAccAddr) := io.dbgAccData }
  }

  when(acquiredNew) { owned := true.B }
  when(releaseOwner) { owned := false.B }

  io.csrRdata := Mux(csrIsOff || (io.csrRen && !csrReadAllowed), 0.U, csrReadData)
  io.rdata := rdata
  io.illegal := illegal
  io.msInit := msInit
  io.owned := owned
  io.un := un
  io.dbgMReadData := mRegs(io.dbgMReadAddr)
  io.dbgAccReadData := accRegs(io.dbgAccReadAddr)
  io.dbgMdReadData := mdRegs(io.dbgMdReadAddr)
  io.dbgAdReadData := adRegs(io.dbgAdReadAddr)
  io.mReadData0 := mRegs(io.mReadAddr0)
  io.mReadData1 := mRegs(io.mReadAddr1)
  io.mReadData2 := mRegs(io.mReadAddr2)
  io.mReadData3 := mRegs(io.mReadAddr3)
  io.mReadData4 := mRegs(io.mReadAddr4)
  io.mReadData5 := mRegs(io.mReadAddr5)
  io.mdReadData0 := mdRegs(io.mdReadAddr0)
  io.mdReadData1 := mdRegs(io.mdReadAddr1)
  io.mdReadData2 := mdRegs(io.mdReadAddr2)
  io.mdReadData3 := mdRegs(io.mdReadAddr3)
  io.mdReadData4 := mdRegs(io.mdReadAddr4)
  io.mdReadData5 := mdRegs(io.mdReadAddr5)
  io.mdReadData6 := mdRegs(io.mdReadAddr6)
  io.accReadData := accRegs(io.accReadAddr)
  io.adReadData := adRegs(io.accReadAddr)
  io.amestype := amestype
  io.amefflags := amefflags
  io.amexsat := amexsat
}

object ZttState {
  val cmdNop = 0.U(4.W)
  val cmdMsettyp = 1.U(4.W)
  val cmdAsettyp = 2.U(4.W)
  val cmdMgettyp = 3.U(4.W)
  val cmdAgettyp = 4.U(4.W)
  val cmdAcquire = 5.U(4.W)
  val cmdRelease = 6.U(4.W)
  val cmdMzeroM = 7.U(4.W)
  val cmdMzeroAcc = 8.U(4.W)

  val csrAmenlen = 0xCC0.U(12.W)
  val csrAmeudsz = 0xCC1.U(12.W)
  val csrAmestype = 0xCC2.U(12.W)
  val csrAmeown = 0xCC3.U(12.W)
  val csrAmefflags = 0xCC4.U(12.W)
  val csrAmexsat = 0xCC5.U(12.W)
  val csrAmestatus = 0x800.U(12.W)
}
