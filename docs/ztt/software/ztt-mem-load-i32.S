.option norvc

/*
 * Bare-metal Ztt full-core int32 memory load self-check.
 *
 * mls.rm loads one row-major int32 M register (16 words) through the real
 * ZttMemEngine/DTLB/TL path.  mmove32.x.m then reads element 0 back into GPR
 * x7, so the self-check covers the load path, the selected M register and the
 * GPR move without relying on a scalar load of the source buffer.
 *
 * The first data word is the raw value 0x3f800000; the programmed datatype is
 * int32, so this is simply a 32-bit element, not a floating-point compare.
 */
.section .text
.globl _start
_start:
    li      t0, (1 << 25)
    csrs    mstatus, t0
    la      t0, fail_loop
    csrw    mtvec, t0
    la      t0, A
    li      t1, 0x48000020          # int32 datatype
    .word   0xa490002b              # ame.acquire
    .word   0xa233002b              # msettyp M0, x6 (t1)
    .word   0xa382802b              # mls.rm M0, (x5)
    .word   0xbe0003ab              # mmove32.x.m x7, M0, x0
    .word   0xa4a0002b              # ame.release
    fence   rw, rw
    li      t0, 0x3f800000
    bne     t2, t0, fail_loop
    la      t0, tohost
    li      t1, 1
    sd      t1, 0(t0)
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
.section .data
.align 6
A:
    .word 0x3f800000, 0x40000000, 0x40400000, 0x40800000
    .word 0x40a00000, 0x40c00000, 0x40e00000, 0x41000000
    .word 0x41100000, 0x41200000, 0x41300000, 0x41400000
    .word 0x41500000, 0x41600000, 0x41700000, 0x41800000
