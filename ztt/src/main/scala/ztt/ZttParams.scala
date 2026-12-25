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

/** Implementation parameters for the Ztt v0.6 prototype.
  *
  * The current baseline is a deliberately small, legal implementation:
  * N=4, UDS=32, 16 M registers, 4 Acc registers, and 32-bit element types.
  * The 32-bit-only datatype set means one square fits exactly in one M/Acc
  * register for every supported datatype; packing and wide-register groups
  * are introduced in a later stage.
  */
case class ZttParams(
    n: Int = 4,
    uds: Int = 32,
    numM: Int = 16,
    numAcc: Int = 4,
    enableDebugPorts: Boolean = true
) {
  require(isPow2(n), "AME_NELEM must be a power of four, so N must be a power of two")
  require(n >= 2, "N must be at least 2")
  require(isPow2(uds), "AME_UNIT_DATATYPE_SIZE must be a power of two")
  require(uds >= 8, "AME_UNIT_DATATYPE_SIZE must be at least 8")
  require(isPow2(numM) && numM >= 16, "AME_NUM_M_REGS must be 16 or 32")
  require(isPow2(numAcc) && numAcc >= 1, "AME_NUM_ACC_REGS must be a power of two")

  val elemsPerSquare: Int = n * n
  val mWidth: Int = elemsPerSquare * uds
  val accWidth: Int = mWidth
  val mIdxWidth: Int = log2Ceil(numM)
  val accIdxWidth: Int = log2Ceil(numAcc)
  val squareWidth: Int = mWidth
  val elemWidth: Int = uds
}

/** 32-bit Ztt datatype descriptors used by the baseline implementation.
  *
  * Descriptor bits follow the v0.6 layout: bit 31 custom, bits 30:8
  * datatype-class properties, bits 7:0 datatype size in bits.
  */
object ZttType {
  // Standard 32-bit integer, non-saturating, round-to-nearest-even.
  val int8: BigInt = BigInt("48000008", 16)
  val uint8: BigInt = BigInt("08000008", 16)
  val int16: BigInt = BigInt("48000010", 16)
  val uint16: BigInt = BigInt("08000010", 16)
  val int32: BigInt = BigInt("48000020", 16)
  val uint32: BigInt = BigInt("08000020", 16)
  // FP32, exp=8, RNE, Inf=1, Denorm=1, FP=1.
  val fp32: BigInt = BigInt("20300120", 16)

  val int64: BigInt = BigInt("48000040", 16)
  val uint64: BigInt = BigInt("08000040", 16)
  val fp64: BigInt = BigInt("2c300140", 16)

  def isIntType(t: UInt): Bool = {
    !t(31) && !t(8) && (t(7, 0) === 8.U || t(7, 0) === 16.U || t(7, 0) === 32.U) &&
      t(26, 9) === 0.U && t(29) === 0.U
  }

  def isInt8(t: UInt): Bool = isIntType(t) && t(7, 0) === 8.U
  def isInt16(t: UInt): Bool = isIntType(t) && t(7, 0) === 16.U
  def isInt32(t: UInt): Bool = isIntType(t) && t(7, 0) === 32.U

  def isSupported(t: UInt): Bool = {
    val custom = t(31)
    val size = t(7, 0)
    val isFloat = t(8)

    val fp32Class = isFloat && size === 32.U &&
      t(30, 26) === 8.U && t(21) === 1.U && t(20) === 1.U &&
      t(19, 9) === 0.U && t(25, 22) <= 4.U

    !custom && (isIntType(t) || fp32Class)
  }

  def isSupportedValue(t: UInt): Bool = isSupported(t)

  def isFloat(t: UInt): Bool = t(8) === 1.U
  def isFP32(t: UInt): Bool = isFloat(t) && isSupported(t)
  def isSigned(t: UInt): Bool = t(30) === 1.U
  def sizeBits(t: UInt): UInt = t(7, 0)
}
