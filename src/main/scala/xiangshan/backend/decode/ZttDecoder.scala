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

  val table: Array[(BitPat, List[BitPat])] = ZttDecode.entries.map { e =>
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
}
