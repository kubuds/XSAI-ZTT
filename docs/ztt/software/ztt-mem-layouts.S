.option norvc

/*
 * Bare-metal Ztt full-core memory-layout self-check.
 *
 * Covers mls.1r, mls.rm, mls.cm, mls.st, mls.tst and the corresponding
 * mss.1r/rm/cm/st/tst stores through the real ZttMemEngine/TLB/TL path:
 *   - each load reads a 4x4 int32 logical square of values 1..16 from the
 *     appropriate input layout and checks all 16 elements via mmove32.x.m;
 *   - each store writes M0=1..16 in its layout to a private output buffer;
 *     the line(s) are invalidated with cbo.inval, then all expected words
 *     (including sentinel gap words for strided layouts) are scalar-checked.
 *
 * Strided layouts use a 32-byte row/column stride.  The current Ztt memory
 * path is uncached and not coherent with the scalar L1D, hence the cbo.inval
 * between Ztt stores and scalar reads.
 */
.section .text
.globl _start
_start:
    li      x14, (1 << 25)
    csrs    mstatus, x14
    lla     x14, fail_loop
    csrw    mtvec, x14

    li      x28, 0x48000020          # int32 datatype
    .word   0xa490002b              # ame.acquire
    .word   0xa23e002b              # msettyp M0, x28

    # ---- loads: expected logical M0 is 1..16 for every layout ----
    la      x5, IN_RM
    .word   0xa362802b              # mls.1r M0, (x5)
    lla     x14, IN_RM
    jal     x1, check_m0_16

    la      x5, IN_CM
    .word   0xa372802b              # mls.cm M0, (x5)
    lla     x14, IN_RM
    jal     x1, check_m0_16

    la      x5, IN_RM
    .word   0xa382802b              # mls.rm M0, (x5)
    lla     x14, IN_RM
    jal     x1, check_m0_16

    la      x5, IN_ST
    li      x6, 32
    .word   0xa862802b              # mls.st M0, (x5), x6
    lla     x14, IN_RM
    jal     x1, check_m0_16

    la      x5, IN_TST
    li      x6, 32
    .word   0xaa62802b              # mls.tst M0, (x5), x6
    lla     x14, IN_RM
    jal     x1, check_m0_16

    # ---- stores: fill M0=1..16, store, invalidate, check memory ----
    # mss.1r
    .word   0xa23e002b              # msettyp M0, x28
    lla     x14, IN_RM
    jal     x1, fill_m0_16
    la      x5, OUT_1R
    .word   0xa392802b              # mss.1r M0, (x5)
    fence   rw, rw
    mv      x9, x5
    .word   0x0004a00f              # cbo.inval (x9)
    addi    x9, x5, 64
    .word   0x0004a00f              # cbo.inval (x9)
    fence   rw, rw
    lla     x14, IN_RM
    mv      x16, x5
    li      x15, 16
    jal     x1, check_mem_n

    # mss.rm
    .word   0xa23e002b              # msettyp M0, x28
    lla     x14, IN_RM
    jal     x1, fill_m0_16
    la      x5, OUT_RM
    .word   0xa3b2802b              # mss.rm M0, (x5)
    fence   rw, rw
    mv      x9, x5
    .word   0x0004a00f              # cbo.inval (x9)
    addi    x9, x5, 64
    .word   0x0004a00f              # cbo.inval (x9)
    fence   rw, rw
    lla     x14, IN_RM
    mv      x16, x5
    li      x15, 16
    jal     x1, check_mem_n

    # mss.cm
    .word   0xa23e002b              # msettyp M0, x28
    lla     x14, IN_RM
    jal     x1, fill_m0_16
    la      x5, OUT_CM
    .word   0xa3a2802b              # mss.cm M0, (x5)
    fence   rw, rw
    mv      x9, x5
    .word   0x0004a00f              # cbo.inval (x9)
    addi    x9, x5, 64
    .word   0x0004a00f              # cbo.inval (x9)
    fence   rw, rw
    lla     x14, IN_CM
    mv      x16, x5
    li      x15, 16
    jal     x1, check_mem_n

    # mss.st
    .word   0xa23e002b              # msettyp M0, x28
    lla     x14, IN_RM
    jal     x1, fill_m0_16
    la      x5, OUT_ST
    li      x6, 32
    .word   0xac62802b              # mss.st M0, (x5), x6
    fence   rw, rw
    mv      x9, x5
    .word   0x0004a00f              # cbo.inval (x9)
    addi    x9, x5, 64
    .word   0x0004a00f              # cbo.inval (x9)
    fence   rw, rw
    lla     x14, IN_ST
    mv      x16, x5
    li      x15, 32
    jal     x1, check_mem_n

    # mss.tst
    .word   0xa23e002b              # msettyp M0, x28
    lla     x14, IN_RM
    jal     x1, fill_m0_16
    la      x5, OUT_TST
    li      x6, 32
    .word   0xae62802b              # mss.tst M0, (x5), x6
    fence   rw, rw
    mv      x9, x5
    .word   0x0004a00f              # cbo.inval (x9)
    addi    x9, x5, 64
    .word   0x0004a00f              # cbo.inval (x9)
    fence   rw, rw
    lla     x14, IN_TST
    mv      x16, x5
    li      x15, 32
    jal     x1, check_mem_n

    .word   0xa4a0002b              # ame.release

    lla     x14, tohost
    li      x15, 1
    sd      x15, 0(x14)
    fence   rw, rw
pass_loop:
    j       pass_loop

fail_loop:
    j       fail_loop

# x14 -> expected words; compares M0[0..15] through mmove32.x.m.
check_m0_16:
    li      x9, 0
    li      x15, 16
.Lchk_m0_loop:
    .word   0xbe9003ab              # mmove32.x.m x7, M0, x9
    lw      x8, 0(x14)
    bne     x7, x8, fail_loop
    addi    x9, x9, 1
    addi    x14, x14, 4
    addi    x15, x15, -1
    bnez    x15, .Lchk_m0_loop
    ret

# x14 -> 16 words; fills M0[0..15] via mmove32.m.x.
fill_m0_16:
    li      x9, 0
    li      x15, 16
.Lfill_m0_loop:
    lw      x8, 0(x14)
    .word   0xb694002b              # mmove32.m.x M0, x8, x9
    addi    x9, x9, 1
    addi    x14, x14, 4
    addi    x15, x15, -1
    bnez    x15, .Lfill_m0_loop
    ret

# x14 -> expected words, x16 -> actual words, x15 -> word count.
check_mem_n:
.Lchk_mem_loop:
    lw      x7, 0(x16)
    lw      x8, 0(x14)
    bne     x7, x8, fail_loop
    addi    x16, x16, 4
    addi    x14, x14, 4
    addi    x15, x15, -1
    bnez    x15, .Lchk_mem_loop
    ret

.section .tohost,"aw",@progbits
.align 6
.globl tohost
tohost: .dword 0
.globl fromhost
fromhost: .dword 0

.section .data
.align 6
IN_RM:
    .word   1, 2, 3, 4
    .word   5, 6, 7, 8
    .word   9, 10, 11, 12
    .word   13, 14, 15, 16
.align 6
IN_CM:
    .word   1, 5, 9, 13
    .word   2, 6, 10, 14
    .word   3, 7, 11, 15
    .word   4, 8, 12, 16
.align 6
IN_ST:
    .word   1, 2, 3, 4, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word   5, 6, 7, 8, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word   9, 10, 11, 12, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word   13, 14, 15, 16, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
.align 6
IN_TST:
    .word   1, 5, 9, 13, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word   2, 6, 10, 14, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word   3, 7, 11, 15, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word   4, 8, 12, 16, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
.align 6
OUT_1R:
    .fill   16, 4, 0xdeadbeef
.align 6
OUT_RM:
    .fill   16, 4, 0xdeadbeef
.align 6
OUT_CM:
    .fill   16, 4, 0xdeadbeef
.align 6
OUT_ST:
    .fill   32, 4, 0xdeadbeef
.align 6
OUT_TST:
    .fill   32, 4, 0xdeadbeef
