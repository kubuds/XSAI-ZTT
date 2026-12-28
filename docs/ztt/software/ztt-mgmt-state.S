.option norvc

/*
 * Bare-metal Ztt management/ownership state self-check.
 *
 * Exercises ame.acquire, ame.release, msettyp, mgettyp, asettyp and agettyp,
 * plus the Ztt capability/ownership CSRs.  The program checks:
 *   - capability reads (amenlen=4, ameudsz=32) and ameown=0 before acquire;
 *   - invalid descriptor acquire returns BAD_DESC (8) without ownership;
 *   - valid acquire returns GRANTED (1) and sets ameown;
 *   - amestype CSR read/write;
 *   - M and Acc datatype set/get;
 *   - re-acquire while owned returns GRANTED and preserves state;
 *   - release clears ownership; re-acquire starts from cleared state.
 * Every check branches to fail_loop on mismatch.
 */
.macro CHECK_EQ reg, value
    li      x8, \value
    bne     \reg, x8, fail_loop
.endm

.section .text
.globl _start
_start:
    li      x14, (1 << 25)
    csrs    mstatus, x14
    lla     x14, fail_loop
    csrw    mtvec, x14

    li      x28, 0x48000020          # int32 datatype
    li      x29, 0x20300120          # fp32 datatype
    li      x6, 0x40                 # reserved acquire descriptor bit

    # Capability and ownership CSRs are readable before acquisition.
    .word   0xcc0023f3              # csrr x7, amenlen
    CHECK_EQ x7, 4
    .word   0xcc1023f3              # csrr x7, ameudsz
    CHECK_EQ x7, 32
    .word   0xcc3023f3              # csrr x7, ameown
    CHECK_EQ x7, 0

    # Invalid descriptor while unowned: BAD_DESC, ownership stays clear.
    .word   0xa49302ab              # ame.acquire x5, x6
    CHECK_EQ x5, 8
    .word   0xcc3023f3              # csrr x7, ameown
    CHECK_EQ x7, 0

    # Valid acquire.
    .word   0xa49002ab              # ame.acquire x5, x0
    CHECK_EQ x5, 1
    .word   0xcc3023f3              # csrr x7, ameown
    CHECK_EQ x7, 1

    # Scalar-type CSR starts at zero, then tracks writes.
    .word   0xcc2023f3              # csrr x7, amestype
    CHECK_EQ x7, 0
    .word   0xcc2e1073              # csrw amestype, x28 (int32)
    .word   0xcc2023f3              # csrr x7, amestype
    CHECK_EQ x7, 0x48000020
    .word   0xcc2e9073              # csrw amestype, x29 (fp32)
    .word   0xcc2023f3              # csrr x7, amestype
    CHECK_EQ x7, 0x20300120

    # M datatype set/get.
    .word   0xa23e00ab              # msettyp M1, x28 (int32)
    .word   0xa22083ab              # mgettyp x7, M1
    CHECK_EQ x7, 0x48000020
    .word   0xa23e812b              # msettyp M2, x29 (fp32)
    .word   0xa22103ab              # mgettyp x7, M2
    CHECK_EQ x7, 0x20300120

    # Acc datatype set/get.
    .word   0xa21e002b              # asettyp Acc0, x28 (int32)
    .word   0xa20003ab              # agettyp x7, Acc0
    CHECK_EQ x7, 0x48000020

    # A second acquire while owned must return GRANTED and preserve state.
    .word   0xa49002ab              # ame.acquire x5, x0
    CHECK_EQ x5, 1
    .word   0xcc3023f3              # csrr x7, ameown
    CHECK_EQ x7, 1
    .word   0xa22083ab              # mgettyp x7, M1
    CHECK_EQ x7, 0x48000020
    .word   0xa22103ab              # mgettyp x7, M2
    CHECK_EQ x7, 0x20300120
    .word   0xa20003ab              # agettyp x7, Acc0
    CHECK_EQ x7, 0x48000020
    .word   0xcc2023f3              # csrr x7, amestype
    CHECK_EQ x7, 0x20300120

    # Release and verify ownership is gone.
    .word   0xa4a0002b              # ame.release
    .word   0xcc3023f3              # csrr x7, ameown
    CHECK_EQ x7, 0

    # Re-acquire and verify release/acquire starts from cleared state.
    .word   0xa49002ab              # ame.acquire x5, x0
    CHECK_EQ x5, 1
    .word   0xcc3023f3              # csrr x7, ameown
    CHECK_EQ x7, 1
    .word   0xa22083ab              # mgettyp x7, M1
    CHECK_EQ x7, 0
    .word   0xa22103ab              # mgettyp x7, M2
    CHECK_EQ x7, 0
    .word   0xa20003ab              # agettyp x7, Acc0
    CHECK_EQ x7, 0
    .word   0xcc2023f3              # csrr x7, amestype
    CHECK_EQ x7, 0

    .word   0xa4a0002b              # ame.release
    .word   0xcc3023f3              # csrr x7, ameown
    CHECK_EQ x7, 0

    lla     x14, tohost
    li      x15, 1
    sd      x15, 0(x14)
    fence   rw, rw
pass_loop:
    j       pass_loop

fail_loop:
    j       fail_loop

.section .tohost,"aw",@progbits
.align 6
.globl tohost
tohost: .dword 0
.globl fromhost
fromhost: .dword 0
