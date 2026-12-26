package xiangshan.backend.decode

import chisel3.util.BitPat
import freechips.rocketchip.util.uintToBitPat
import xiangshan._
import xiangshan.backend.fu.FuType
import ztt.ZttDecode

/** XSAI decode entries for the Ztt v0.6 instruction set.
  *
  * All instructions are issued as FuType.ztt with the raw 32-bit instruction
  * carried through IMM_ZTT.  Two integer GPR sources and one integer GPR
  * destination are reserved for every encoding; ZttFU decides at completion
  * whether a destination writeback is actually required.
  */
object ZttXSDecoder {
  private def toBitPat(mask: BigInt, value: BigInt): BitPat = {
    val bits = new StringBuilder("b")
    for (i <- 31 to 0 by -1) {
      if (((mask >> i) & 1) != 0) {
        bits.append(if (((value >> i) & 1) != 0) '1' else '0')
      } else {
        bits.append('?')
      }
    }
    BitPat(bits.toString)
  }

  // Encodings whose destination is an X register rather than an M/Acc operand.
  private val gprWriters = Set(
    "ame.acquire", "agettyp", "mgettyp",
    "mmove8.x.m", "mmove16.x.m", "mmove32.x.m", "mmove64.x.m"
  )

  val zttTable: Array[(BitPat, List[BitPat])] = ZttDecode.entries.map { e =>
    toBitPat(e.mask, e.value) -> XSDecode(
      src1 = SrcType.reg,
      src2 = SrcType.reg,
      src3 = SrcType.X,
      fu = FuType.ztt,
      fuOp = FuOpType.X,
      selImm = SelImm.IMM_ZTT,
      uopSplitType = UopSplitType.X,
      xWen = gprWriters.contains(e.name),
      noSpec = true
    ).generate()
  }.toArray

  private val zttCsrAddrs = Seq(0x800, 0xCC0, 0xCC1, 0xCC2, 0xCC3, 0xCC4, 0xCC5)
  private val csrFunct3 = Seq(1, 2, 3, 5, 6, 7)

  val csrTable: Array[(BitPat, List[BitPat])] = (
    for (addr <- zttCsrAddrs; f3 <- csrFunct3) yield {
      val value = (BigInt(addr) << 20) | (BigInt(f3) << 12) | 0x73
      toBitPat(BigInt("fff0707f", 16), value) -> XSDecode(
        src1 = SrcType.reg,
        src2 = SrcType.reg,
        src3 = SrcType.X,
        fu = FuType.ztt,
        fuOp = FuOpType.X,
        selImm = SelImm.IMM_ZTT,
        uopSplitType = UopSplitType.X,
        xWen = true,
        noSpec = true
      ).generate()
    }
  ).toArray

  val table: Array[(BitPat, List[BitPat])] = zttTable ++ csrTable
}
