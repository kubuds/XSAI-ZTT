.option norvc

/*
 * Bare-metal Ztt full-core int32 store plus cache-maintenance self-check.
 *
 * A scalar load warms the target line into L1D.  mss.rm then writes zero
 * through the Ztt uncached TL path.  A scalar load without maintenance would
 * still observe the warmed line (see ztt-mem-store-i32-scalar.S), so this test
 * issues cbo.inval on the line before the final scalar load and expects to see
 * the Ztt store.  This is the software cache-maintenance workaround required
 * by the current uncached Ztt memory integration.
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
    .word   0x0003200f              # cbo.inval (x6)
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
