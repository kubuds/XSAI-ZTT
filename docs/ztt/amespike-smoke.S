.option norvc
.section .text
.globl _start
_start:
    li      t0, (1 << 25)
    csrs    mstatus, t0             # enable AME state (mstatus.MS)
    li      t0, 0x48000020          # AME int32 datatype encoding
    li      t1, 1
    .word   0xa490002b | (1 << 7)    # ame.acquire rd=x1
    .word   0xa230002b | (5 << 15)   # msettyp md=0, rs1=x5
    .word   0xa4a0002b               # ame.release
    la      t2, tohost
    sd      t1, 0(t2)
    fence   rw, rw
1:  j       1b
.section .tohost,"aw",@progbits
.align 6
.globl tohost
tohost: .dword 0
.globl fromhost
fromhost: .dword 0
