.option norvc

/*
 * Bare-metal Ztt full-core exception / boundary / state-transition self-check.
 *
 * The trap handler checks both the expected mcause and the faulting mepc,
 * advances mepc past the trapping instruction and maintains a trap count.
 * Covered cases:
 *   1. Ztt operation without ownership                 -> illegal (2)
 *   2. Ztt state-CSR read without ownership            -> illegal (2)
 *   3. mstatus.MS off (while unowned, using a normally
 *      ownership-free capability CSR read)             -> illegal (2)
 *   4. CSRRW to read-only amenlen                      -> illegal (2)
 *   5. CSRRS/CSRRC write attempt to amenlen with rs1
 *      field non-zero but X[rs1] == 0                   -> illegal (2)
 *   6. CSRRWI/CSRRSI/CSRRCI write attempts to amenlen  -> illegal (2)
 *   7. Out-of-range M indices (M16, M31)                -> illegal (2)
 *   8. Out-of-range Acc index (Acc4)                    -> illegal (2)
 * Then, without a trap, a mismatched madd.ew datatype tuple sets
 * amestatus.UN, leaves the destination unchanged, and clearing amestatus
 * clears UN.
 *
 * Misaligned Ztt load/store traps are covered by
 * ZttMisalignedIntegrationTest but are not included here: the current XSAI
 * Ztt exception path does not supply the Ztt effective address to mtval, so
 * a full-core Difftest would fail on mtval before the handler runs.
 */
.section .text
.globl _start
_start:
    li      x14, (1 << 25)
    csrs    mstatus, x14
    lla     x14, trap_handler
    csrw    mtvec, x14

    li      x28, 0x48000020          # int32 datatype
    li      x29, 0x20300120          # fp32 datatype
    li      x23, 0                   # trap count

    # 1. Ztt operation without ownership.
    lla     x24, .Ltrap_no_owner_op
    li      x25, 2
.Ltrap_no_owner_op:
    .word   0xa23e002b              # msettyp M0, x28

    # 2. Ztt state CSR read without ownership.
    lla     x24, .Ltrap_no_owner_csr
    li      x25, 2
.Ltrap_no_owner_csr:
    .word   0xcc2023f3              # csrr x7, amestype

    # 3. mstatus.MS off while still unowned.  Reading ameown is normally
    # allowed without ownership, so this isolates the MS-off illegal check.
    lla     x24, .Ltrap_ms_off
    li      x25, 2
    li      x14, (3 << 25)
    csrc    mstatus, x14
.Ltrap_ms_off:
    .word   0xcc3023f3              # csrr x7, ameown
    li      x14, (1 << 25)
    csrs    mstatus, x14

    # Still unowned after the traps.
    .word   0xcc3023f3              # csrr x7, ameown
    li      x8, 0
    bne     x7, x8, fail_loop

    .word   0xa49002ab              # ame.acquire x5, x0
    li      x8, 1
    bne     x5, x8, fail_loop

    # Highest legal register indices in the 16-M / 4-Acc baseline.
    .word   0xa23e07ab              # msettyp M15, x28
    .word   0xa22783ab              # mgettyp x7, M15
    li      x8, 0x48000020
    bne     x7, x8, fail_loop
    .word   0xa21e01ab              # asettyp Acc3, x28
    .word   0xa20183ab              # agettyp x7, Acc3
    li      x8, 0x48000020
    bne     x7, x8, fail_loop

    # 4. Write to read-only amenlen.
    lla     x24, .Ltrap_ro_csrrw
    li      x25, 2
.Ltrap_ro_csrrw:
    .word   0xcc001073              # csrw amenlen, x0

    # 5. CSRRS/CSRRC with a non-zero rs1 field, although X[1] is zero.
    lla     x24, .Ltrap_ro_csrrs
    li      x25, 2
    li      x1, 0
.Ltrap_ro_csrrs:
    .word   0xcc00a3f3              # csrrs x7, amenlen, x1
    lla     x24, .Ltrap_ro_csrrc
    li      x25, 2
.Ltrap_ro_csrrc:
    .word   0xcc00b3f3              # csrrc x7, amenlen, x1

    # 6. Immediate CSR write forms with a non-zero field.
    lla     x24, .Ltrap_ro_csrrwi
    li      x25, 2
.Ltrap_ro_csrrwi:
    .word   0xcc00d3f3              # csrrwi x7, amenlen, 1
    lla     x24, .Ltrap_ro_csrrsi
    li      x25, 2
.Ltrap_ro_csrrsi:
    .word   0xcc00e3f3              # csrrsi x7, amenlen, 1
    lla     x24, .Ltrap_ro_csrrci
    li      x25, 2
.Ltrap_ro_csrrci:
    .word   0xcc00f3f3              # csrrci x7, amenlen, 1

    # 7. Out-of-range M indices: first and last fields with the MSB set.
    lla     x24, .Ltrap_m16
    li      x25, 2
.Ltrap_m16:
    .word   0xa23e082b              # msettyp M16, x28
    lla     x24, .Ltrap_m31
    li      x25, 2
.Ltrap_m31:
    .word   0xa23e0fab              # msettyp M31, x28

    # 8. Out-of-range Acc index (Acc4).
    lla     x24, .Ltrap_oob
    li      x25, 2
.Ltrap_oob:
    .word   0xa21e022b              # asettyp Acc4, x28

    # Unsupported datatype tuple: M0=int32, M1=fp32, M2=int32; madd.ew
    # has a mismatched tuple.  It must set UN, leave M2 unchanged, and
    # clearing amestatus must clear UN.  None of these traps.
    .word   0xa23e002b              # msettyp M0, x28 (int32)
    .word   0xa23e80ab              # msettyp M1, x29 (fp32)
    .word   0xa23e012b              # msettyp M2, x28 (int32)
    .word   0x0410012b              # madd.ew M2, M0, M1 (unsupported tuple)
    .word   0x800023f3              # csrr x7, amestatus
    li      x8, 1
    bne     x7, x8, fail_loop
    .word   0xbe0103ab              # mmove32.x.m x7, M2, x0
    li      x8, 0
    bne     x7, x8, fail_loop
    .word   0x80001073              # csrw amestatus, x0
    .word   0x800023f3              # csrr x7, amestatus
    li      x8, 0
    bne     x7, x8, fail_loop

    li      x8, 12
    bne     x23, x8, fail_loop

    .word   0xa4a0002b              # ame.release

    lla     x14, tohost
    li      x15, 1
    sd      x15, 0(x14)
    fence   rw, rw
pass_loop:
    j       pass_loop

fail_loop:
    j       fail_loop

# Trap handler.  x23 = trap count, x24 = expected mepc, x25 = expected
# mcause; x26/x27 are scratch.  Synchronous exceptions only.
.align 2
trap_handler:
    csrr    x26, mcause
    bne     x26, x25, trap_fail
    csrr    x26, mepc
    bne     x26, x24, trap_fail
    addi    x23, x23, 1
    addi    x26, x26, 4
    csrw    mepc, x26
    mret
trap_fail:
    j       fail_loop

.section .tohost,"aw",@progbits
.align 6
.globl tohost
tohost: .dword 0
.globl fromhost
fromhost: .dword 0
