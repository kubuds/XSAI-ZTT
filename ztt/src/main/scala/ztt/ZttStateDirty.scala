package ztt

import chisel3._
import chisel3.util._

/** Classify Ztt instructions that do not modify any Ztt architectural state.
  *
  * Keep this list in sync with AME_spike's ztt_opcode_may_modify_state(): an
  * acquire/release, type read, mss.1r, or M-to-x scalar move must not make
  * mstatus.MS dirty.
  */
object ZttStateDirty {
  private val readOnlyNames = Seq(
    "ame.acquire",
    "ame.release",
    "agettyp",
    "mgettyp",
    "mss.1r",
    "mmove8.x.m",
    "mmove16.x.m",
    "mmove32.x.m",
    "mmove64.x.m"
  )

  private val readOnlyPatterns = readOnlyNames.map { name =>
    val entry = ZttDecode.byName(name)
    (entry.mask, entry.value)
  }

  def mayModify(instr: UInt): Bool = {
    val bits = instr(31, 0)
    val readOnly = readOnlyPatterns.map { case (mask, value) =>
      (bits & mask.U(32.W)) === value.U(32.W)
    }.reduce(_ || _)
    !readOnly
  }
}
