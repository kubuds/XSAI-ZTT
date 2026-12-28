.option norvc

/*
 * Bare-metal Ztt full-core int32 4x4 GEMM (one iteration).
 *
 * This is the short full-core variant of ztt-gemm-i32-inline.S.  A and B are
 * row-major 1..16 (signed int32); one iteration computes C = A * B with
 * mmulacc.2d and writes C through the Ztt memory path.  The scalar compare
 * loop invalidates the C line with cbo.inval after the Ztt stores; the line is
 * warmed beforehand so this exercises the current software cache-maintenance
 * requirement.  The 16-iteration file is the larger workload; this variant is
 * sized for the current full-core simulation speed.
 */
.section .text
.globl _start
_start:
    li      t0, (1 << 25)
    csrs    mstatus, t0
    lla     t0, trap_handler
    csrw    mtvec, t0

    lla     s1, A
    lla     s2, B
    lla     s3, C
    li      s0, 1
    lw      t4, 0(s3)               # make the C line present in L1D

gemm_loop:
    mv      t0, s1
    mv      t1, s2
    mv      t2, s3
    li      t3, 0x48000020          # int32 datatype

    .word   0xa490002b              # ame.acquire
    .word   0xa23e002b              # msettyp M0, x28
    .word   0xa23e00ab              # msettyp M1, x28
    .word   0xa23e012b              # msettyp M2, x28
    .word   0xa23e01ab              # msettyp M3, x28
    .word   0xa21e002b              # asettyp Acc0, x28
    .word   0xa382802b              # mls.rm M0, (x5)
    .word   0xa38300ab              # mls.rm M1, (x6)
    .word   0xa38381ab              # mls.rm M3, (x7)
    .word   0xa3d1802b              # mmov.a.m Acc0, M3
    .word   0x9410002b              # mmulacc.2d Acc0, M0, M1
    .word   0xa3c0012b              # mmov.m.a M2, Acc0
    .word   0xa3b3812b              # mss.rm M2, (x7)
    .word   0xa4a0002b              # ame.release
    fence   rw, rw

    addi    s0, s0, -1
    bnez    s0, gemm_loop

    .word   0x0009a00f              # cbo.inval (x19) -- invalidate C line
    fence   rw, rw

    lla     t0, C
    lla     t1, EXPECTED
    li      t2, 16
compare_loop:
    lw      t3, 0(t0)
    lw      t4, 0(t1)
    bne     t3, t4, fail_loop
    addi    t0, t0, 4
    addi    t1, t1, 4
    addi    t2, t2, -1
    bnez    t2, compare_loop

    lla     t0, tohost
    li      t1, 1
    sd      t1, 0(t0)
    fence   rw, rw
pass_loop:
    j       pass_loop

fail_loop:
    j       fail_loop

trap_handler:
    j       fail_loop

.section .tohost,"aw",@progbits
.align 6
.globl tohost
tohost: .dword 0
.globl fromhost
fromhost: .dword 0

.section .data
.align 6
A:
    .word 1, 2, 3, 4
    .word 5, 6, 7, 8
    .word 9, 10, 11, 12
    .word 13, 14, 15, 16
B:
    .word 1, 2, 3, 4
    .word 5, 6, 7, 8
    .word 9, 10, 11, 12
    .word 13, 14, 15, 16
C:
    .word 0, 0, 0, 0
    .word 0, 0, 0, 0
    .word 0, 0, 0, 0
    .word 0, 0, 0, 0
EXPECTED:
    .word 90, 100, 110, 120
    .word 202, 228, 254, 280
    .word 314, 356, 398, 440
    .word 426, 484, 542, 600
