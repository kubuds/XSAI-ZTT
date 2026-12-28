.option norvc

/*
 * Bare-metal Ztt full-core move-field self-check.
 *
 * The Ztt v0.6 debug moves use the spec's unusual operand field order:
 *   mmove*.m.x md, rs2, rs1: rs2[19:15] is the GPR data, rs1[24:20] the position.
 *   mmove*.x.m rd, ms2, rs1: ms2[19:15] is the M source, rs1[24:20] the position.
 * The position register is x20 (a high GPR), so this also verifies that the
 * position GPR number is not mistaken for an M index.  x5 holds the data and
 * x20 holds position zero.  The test runs every move width and checks the
 * zero-extended readback.
 */
.section .text
.globl _start
_start:
    li      x14, (1 << 25)
    csrs    mstatus, x14
    lla     x14, fail_loop
    csrw    mtvec, x14
    .word   0xa490002b              # ame.acquire
    li      x5, 0x0123456789abcdef
    li      x20, 0
    li      x6, 0xef
    .word   0xb34280ab              # mmove8.m.x M1, x5, x20
    .word   0xbb4083ab              # mmove8.x.m x7, M1, x20
    bne     x7, x6, fail_loop
    li      x6, 0xcdef
    .word   0xb54280ab              # mmove16.m.x M1, x5, x20
    .word   0xbd4083ab              # mmove16.x.m x7, M1, x20
    bne     x7, x6, fail_loop
    li      x6, 0x89abcdef
    .word   0xb74280ab              # mmove32.m.x M1, x5, x20
    .word   0xbf4083ab              # mmove32.x.m x7, M1, x20
    bne     x7, x6, fail_loop
    li      x6, 0x123456789abcdef
    .word   0xb94280ab              # mmove64.m.x M1, x5, x20
    .word   0xc14083ab              # mmove64.x.m x7, M1, x20
    bne     x7, x6, fail_loop
    .word   0xa4a0002b              # ame.release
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
