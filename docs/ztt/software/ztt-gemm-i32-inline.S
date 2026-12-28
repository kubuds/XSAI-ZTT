.option norvc

/*
 * Bare-metal Ztt int32 4x4 GEMM workload, fully inlined.
 *
 * A and B are row-major 1..16 (signed int32).  One iteration computes
 * C = C + A * B through M0/M1/M2/M3 and Acc0.  The loop runs 16 times, so the
 * expected final C is 16 * (A * B), which fits in signed int32.
 *
 * Ztt memory uses the uncached TL path.  The scalar compare loop therefore
 * invalidates the C cache line (cbo.inval) after the Ztt stores; without that
 * maintenance the scalar loads can observe a stale L1D copy.  The line is
 * explicitly warmed before the Ztt loop so this test exercises that case.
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
    li      s0, 16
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
    .word 1440, 1600, 1760, 1920
    .word 3232, 3648, 4064, 4480
    .word 5024, 5696, 6368, 7040
    .word 6816, 7744, 8672, 9600
