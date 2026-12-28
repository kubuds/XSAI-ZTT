package ztt

import chisel3._
import chisel3.util._

/** Classify Ztt instructions that do not modify any Ztt architectural state.
  *
  * Keep this list in sync with AME_spike's ztt_opcode_may_modify_state(): an
  * acquire/release, type read, mss.1r, or M-to-x scalar move must not make
  * mstatus.MS dirty.  Ztt CSR accesses are classified from their CSR address
  * and write semantics: reads and CSRRW/CSRRS write-to-read-only attempts do
  * not dirty, while actual writes to writable Ztt CSRs do.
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

  private val writableCsrs = Seq(0xCC2, 0xCC4, 0xCC5, 0x800)

  def mayModify(instr: UInt): Bool = {
    val bits = instr(31, 0)
    val readOnly = readOnlyPatterns.map { case (mask, value) =>
      (bits & mask.U(32.W)) === value.U(32.W)
    }.reduce(_ || _)

    // Ztt CSR reads do not change AME state and must not make mstatus.MS
    // dirty.  Only an actual write to a writable Ztt CSR (CC2/CC4/CC5/800)
    // does.  CSRRW/CSRRWI always write; CSRRS/CSRRC/CSRRSI/CSRRCI address an
    // implicit write only when their rs1/zimm field is non-zero (matching the
    // reference CSR write semantics, even if that register's runtime value is
    // zero).
    val isCsr = bits(6, 0) === 0x73.U
    val csrAddr = bits(31, 20)
    val writableTarget = writableCsrs.map(addr => csrAddr === addr.U).reduce(_ || _)
    val funct3 = bits(14, 12)
    val srcField = bits(19, 15)
    val csrWrites = Mux(
      funct3 === 1.U || funct3 === 5.U,
      true.B,
      Mux(
        funct3 === 2.U || funct3 === 3.U || funct3 === 6.U || funct3 === 7.U,
        srcField =/= 0.U,
        false.B
      )
    )
    Mux(isCsr, writableTarget && csrWrites, !readOnly)
  }
}
