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

/** Small integration wrapper for the state block and the current integer
  * execution slice.  The raw-instruction port is independent of the command
  * port; a user must not drive both in the same cycle.
  */
class ZttCore(val p: ZttParams = ZttParams()) extends Module {
  val io = IO(new Bundle {
    val msNonOff = Input(Bool())

    // Architectural command path (resource/datatype/state operations).
    val cmd = Input(UInt(4.W))
    val idx = Input(UInt(5.W))
    val xdata = Input(UInt(64.W))

    // Raw Ztt instruction path.
    val rawValid = Input(Bool())
    val rawInstr = Input(UInt(32.W))
    val rawRs1 = Input(UInt(64.W))
    val rawRs2 = Input(UInt(64.W))
    val rawIllegal = Output(Bool())
    val rawUnSet = Output(Bool())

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
  })

  val state = Module(new ZttState(p))
  val exec = Module(new ZttExec(p))

  // Command/CSR path.
  state.io.msNonOff := io.msNonOff
  state.io.cmd := io.cmd
  state.io.idx := io.idx
  state.io.xdata := io.xdata
  state.io.csrAddr := io.csrAddr
  state.io.csrRen := io.csrRen
  state.io.csrWen := io.csrWen
  state.io.csrWdata := io.csrWdata
  state.io.dbgMWe := io.dbgMWe
  state.io.dbgMAddr := io.dbgMAddr
  state.io.dbgMData := io.dbgMData
  state.io.dbgMReadAddr := io.dbgMReadAddr
  state.io.dbgAccWe := io.dbgAccWe
  state.io.dbgAccAddr := io.dbgAccAddr
  state.io.dbgAccData := io.dbgAccData
  state.io.dbgAccReadAddr := io.dbgAccReadAddr
  state.io.dbgMdReadAddr := io.dbgMdReadAddr
  state.io.dbgAdReadAddr := io.dbgAdReadAddr

  // Raw instruction path.
  exec.io.instr := io.rawInstr
  exec.io.rs1 := io.rawRs1
  exec.io.rs2 := io.rawRs2
  exec.io.owned := state.io.owned
  exec.io.amestype := state.io.amestype
  exec.io.accData := state.io.accReadData
  exec.io.adType := state.io.adReadData

  state.io.mReadAddr0 := exec.io.mReadAddr0
  state.io.mReadAddr1 := exec.io.mReadAddr1
  state.io.mReadAddr2 := exec.io.mReadAddr2
  state.io.accReadAddr := exec.io.accReadAddr
  state.io.mdReadAddr0 := exec.io.mdReadAddr0
  state.io.mdReadAddr1 := exec.io.mdReadAddr1
  state.io.mdReadAddr2 := exec.io.mdReadAddr2
  exec.io.mData0 := state.io.mReadData0
  exec.io.mData1 := state.io.mReadData1
  exec.io.mData2 := state.io.mReadData2
  exec.io.md0 := state.io.mdReadData0
  exec.io.md1 := state.io.mdReadData1
  exec.io.md2 := state.io.mdReadData2

  state.io.mWriteEn := io.rawValid && exec.io.mWriteEn
  state.io.mWriteAddr := exec.io.mWriteAddr
  state.io.mWriteData := exec.io.mWriteData
  state.io.mWriteEn1 := io.rawValid && exec.io.mWriteEn1
  state.io.mWriteAddr1 := exec.io.mWriteAddr1
  state.io.mWriteData1 := exec.io.mWriteData1
  state.io.accWriteEn := io.rawValid && exec.io.accWen
  state.io.accWriteAddr := exec.io.accAddr
  state.io.accWriteData := exec.io.accWriteData
  state.io.unSet := io.rawValid && exec.io.mUnSet

  io.rawIllegal := io.rawValid && (exec.io.illegal || !state.io.owned)
  io.rawUnSet := io.rawValid && state.io.un
  io.csrRdata := state.io.csrRdata
  io.rdata := state.io.rdata
  io.illegal := state.io.illegal
  io.msInit := state.io.msInit
  io.owned := state.io.owned
  io.un := state.io.un
  io.dbgMReadData := state.io.dbgMReadData
  io.dbgAccReadData := state.io.dbgAccReadData
  io.dbgMdReadData := state.io.dbgMdReadData
  io.dbgAdReadData := state.io.dbgAdReadData
}
