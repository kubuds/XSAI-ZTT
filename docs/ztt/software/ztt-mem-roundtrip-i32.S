.option norvc

/*
 * Bare-metal Ztt full-core int32 store/load round trip.
 *
 * mss.rm stores a cleared M0 (16 zero words) through the Ztt memory path.
 * mls.rm immediately reloads the same row-major block and mmove32.x.m reads
 * element 0 into GPR x7.  Both the store and the load use the ZttMemEngine
 * uncached TL path, so this test demonstrates that the Ztt store data reaches
 * the memory targeted by the Ztt load path (the scalar L1D path is deliberately
 * not used here).
 */
.section .text
.globl _start
_start:
    li      t0, (1 << 25)
    csrs    mstatus, t0
    la      t0, fail_loop
    csrw    mtvec, t0
    li      t0, 0x48000020          # int32 datatype
    la      t1, OUT
    .word   0xa490002b              # ame.acquire
    .word   0xa232802b              # msettyp M0, x5
    .word   0xa3b3002b              # mss.rm M0, (x6)
    .word   0xa383002b              # mls.rm M0, (x6)
    .word   0xbe0003ab              # mmove32.x.m x7, M0, x0
    .word   0xa4a0002b              # ame.release
    fence   rw, rw
    li      t0, 0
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
OUT:
    .word 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
    .word 0xdeadbeef, 0xdeadbeef, 0xdeadbeef, 0xdeadbeef
