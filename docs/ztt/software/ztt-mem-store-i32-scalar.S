.option norvc

/*
 * Known-failing reproducer: Ztt store followed by a cached scalar load without
 * cache maintenance.
 *
 * This is the control for ztt-mem-store-i32-cbo.S.  The scalar preload warms
 * the line in L1D, the Ztt mss.rm writes zero through the uncached TL path,
 * and the final scalar load still returns 0xdeadbeef (the reference expects
 * zero).  Do not include this file in the green full-core suite until the Ztt
 * memory path is made coherent with the scalar L1D or an in-core cache
 * maintenance operation is added.  It is kept as a small Difftest reproducer.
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
    lw      t2, 0(t1)               # cache the line before the Ztt store
    .word   0xa490002b              # ame.acquire
    .word   0xa232802b              # msettyp M0, x5
    .word   0xa3b3002b              # mss.rm M0, (x6)
    .word   0xa4a0002b              # ame.release
    fence   rw, rw
    fence   rw, rw
    lw      s0, 0(t1)
    bnez    s0, fail_loop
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
