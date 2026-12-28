.option norvc

/*
 * High-register read/write control for the full-core build.
 *
 * This is not a Ztt instruction test.  It isolates a generated-model build
 * problem: with VSimTop_MEFreeList__0.cpp compiled at -O2, any architectural
 * write to x16-x31 trips a false intFreeList assertion (MEFreeList.sv:1158),
 * even though the RAT contains the high register.  Compiling that one
 * generated object at -O1 makes the same test pass.  The full-core emulator
 * used for the Ztt memory/GEMM validation uses that O1 workaround.
 */
.section .text
.globl _start
_start:
    li      t0, (1 << 25)
    csrs    mstatus, t0
    la      t0, fail_loop
    csrw    mtvec, t0
    addi    s2, zero, 0x123          # x18
    addi    s0, s2, 0x111            # x8 sourced from x18
    li      t0, 0x234
    bne     s0, t0, fail_loop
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
