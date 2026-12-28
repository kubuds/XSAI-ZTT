.option norvc

/*
 * Bare-metal Ztt FP32 4x4 sgemm microkernel workload, fully inlined.
 *
 * This avoids C function calls and the host FPU.  A and B are row-major
 * 1.0f..16.0f; the microkernel is executed 16 times with C accumulating, then
 * C is compared word-for-word with 16 * (A * B).
 *
 * Status: expected-failing reproducer on the current XSAI full-core model.
 * ZttMem accepts only int32 typed memory layouts, and the XSAI ZttExec 2D
 * arithmetic path currently requires int32 operands, so the FP32 mls.rm/mss.rm
 * transfers set UN without moving data and mmulacc.2d does not produce an FP32
 * result.  The same kernel completed on the QEMU AME model (software report);
 * use ztt-gemm-i32-inline.S for the currently supported full-core workload.
 */
.section .text
.globl _start
_start:
    li      t0, (1 << 25)
    csrs    mstatus, t0
    la      t0, trap_handler
    csrw    mtvec, t0

    la      s1, A
    la      s2, B
    la      s3, C
    li      s0, 16

gemm_loop:
    mv      t0, s1
    mv      t1, s2
    mv      t2, s3
    li      t3, 0x20300120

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

    la      t0, C
    la      t1, EXPECTED
    li      t2, 16
compare_loop:
    lw      t3, 0(t0)
    lw      t4, 0(t1)
    bne     t3, t4, fail_loop
    addi    t0, t0, 4
    addi    t1, t1, 4
    addi    t2, t2, -1
    bnez    t2, compare_loop

    la      t0, tohost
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
    .word 0x3f800000, 0x40000000, 0x40400000, 0x40800000
    .word 0x40a00000, 0x40c00000, 0x40e00000, 0x41000000
    .word 0x41100000, 0x41200000, 0x41300000, 0x41400000
    .word 0x41500000, 0x41600000, 0x41700000, 0x41800000
B:
    .word 0x3f800000, 0x40000000, 0x40400000, 0x40800000
    .word 0x40a00000, 0x40c00000, 0x40e00000, 0x41000000
    .word 0x41100000, 0x41200000, 0x41300000, 0x41400000
    .word 0x41500000, 0x41600000, 0x41700000, 0x41800000
C:
    .word 0, 0, 0, 0
    .word 0, 0, 0, 0
    .word 0, 0, 0, 0
    .word 0, 0, 0, 0
EXPECTED:
    .word 0x44b40000, 0x44c80000, 0x44dc0000, 0x44f00000
    .word 0x454a0000, 0x45640000, 0x457e0000, 0x458c0000
    .word 0x459d0000, 0x45b20000, 0x45c70000, 0x45dc0000
    .word 0x45d50000, 0x45f20000, 0x46078000, 0x46160000
