/*
 * A small AME Ztt v0.6 FP32 GEMM tile and a CBLAS-style wrapper.
 *
 * The microkernel assumes the N=4, UDS=32, at least 4 M registers and at
 * least 1 accumulator register profile.  It uses M0/M1/M2/M3/Acc0 and the
 * program must leave mstatus.MS enabled.  The microkernel address space is
 * the ordinary process address space; it is intended for a Linux user-mode
 * Ztt implementation (or the matching bare-metal environment).
 *
 * This file is a standalone software-adaptation header.  The small assembly
 * kernel is emitted as a translation-unit-local symbol so the header can be
 * included independently by OpenBLAS and llama.cpp objects.
 */
#ifndef ZTT_SGEMM_H
#define ZTT_SGEMM_H

#if defined(__riscv) && (__riscv_xlen == 64) && !defined(ZTT_SGEMM_DISABLE)

#include <stdint.h>

/* CBLAS enum values used by the OpenBLAS hook.  They are passed as ints so
 * this header does not need to include cblas.h. */
#define ZTT_ORDER_ROW_MAJOR 101
#define ZTT_ORDER_COL_MAJOR 102
#define ZTT_NO_TRANS        111
#define ZTT_TRANS           112
#define ZTT_CONJ_NO_TRANS   113
#define ZTT_CONJ_TRANS      114

/*
 * ame.acquire; msettyp M0..M3, fp32; asettyp Acc0, fp32;
 * mls.rm A/B/C; mmov.a.m C->Acc; mmulacc.2d A*B; mmov.m.a Acc->M2;
 * mss.rm result; ame.release.
 *
 * The asm symbol is local to the translation unit, so including the header
 * in several objects does not create a duplicate global symbol.
 */
__asm__(
    ".text\n"
    ".balign 4\n"
    ".local ztt_gemm4x4_add_f32\n"
    ".type ztt_gemm4x4_add_f32, @function\n"
    "ztt_gemm4x4_add_f32:\n"
    "    mv      t0, a0\n"
    "    mv      t1, a1\n"
    "    mv      t2, a2\n"
    "    li      t3, 0x20300120\n"
    "    .word   0xa490002b\n"
    "    .word   0xa230002b | (0 << 7) | (28 << 15)\n"
    "    .word   0xa230002b | (1 << 7) | (28 << 15)\n"
    "    .word   0xa230002b | (2 << 7) | (28 << 15)\n"
    "    .word   0xa230002b | (3 << 7) | (28 << 15)\n"
    "    .word   0xa210002b | (0 << 7) | (28 << 15)\n"
    "    .word   0xa380002b | (0 << 7) | (5 << 15)\n"
    "    .word   0xa380002b | (1 << 7) | (6 << 15)\n"
    "    .word   0xa380002b | (3 << 7) | (7 << 15)\n"
    "    .word   0xa3d0002b | (0 << 7) | (3 << 15)\n"
    "    .word   0x9400002b | (0 << 7) | (0 << 15) | (1 << 20)\n"
    "    .word   0xa3c0002b | (2 << 7) | (0 << 15)\n"
    "    .word   0xa3b0002b | (2 << 7) | (7 << 15)\n"
    "    .word   0xa4a0002b\n"
    "    fence   rw, rw\n"
    "    ret\n"
    ".size ztt_gemm4x4_add_f32, .-ztt_gemm4x4_add_f32\n"
);

extern void ztt_gemm4x4_add_f32(const float *a, const float *b, float *c);

static inline int ztt_is_trans(int trans) {
    return trans == ZTT_TRANS || trans == ZTT_CONJ_TRANS;
}

static inline float ztt_matrix_get(const float *m, int ld, int order,
                                   int trans, int i, int j) {
    if (order == ZTT_ORDER_COL_MAJOR) {
        return trans ? m[j + i * ld] : m[i + j * ld];
    }
    return trans ? m[j * ld + i] : m[i * ld + j];
}

static inline void ztt_matrix_set(float *m, int ld, int order,
                                  int i, int j, float value) {
    if (order == ZTT_ORDER_COL_MAJOR) {
        m[i + j * ld] = value;
    } else {
        m[i * ld + j] = value;
    }
}

/*
 * CBLAS-style FP32 sgemm:
 *   C = alpha * op(A) * op(B) + beta * C
 * with the standard CBLAS order and transpose enum values.
 *
 * The general routine tiles the output in 4x4 blocks, packs one 4x4 block
 * of A and B at a time into contiguous row-major scratch arrays, and calls
 * the Ztt microkernel.  It is a functional port, not a performance-tuned
 * OpenBLAS replacement.
 */
static __attribute__((unused)) void ztt_sgemm_f32(
    int order, int trans_a, int trans_b,
    int m, int n, int k,
    float alpha, const float *a, int lda,
    const float *b, int ldb,
    float beta, float *c, int ldc) {

    const int ta = ztt_is_trans(trans_a);
    const int tb = ztt_is_trans(trans_b);

    if (m <= 0 || n <= 0) {
        return;
    }

    /* BLAS permits avoiding use of A and B when alpha is zero or k is zero. */
    if (alpha == 0.0f || k == 0) {
        for (int j = 0; j < n; ++j) {
            for (int i = 0; i < m; ++i) {
                if (beta == 0.0f) {
                    ztt_matrix_set(c, ldc, order, i, j, 0.0f);
                } else {
                    float old = ztt_matrix_get(c, ldc, order, 0, i, j);
                    ztt_matrix_set(c, ldc, order, i, j, beta * old);
                }
            }
        }
        return;
    }

    for (int i0 = 0; i0 < m; i0 += 4) {
        for (int j0 = 0; j0 < n; j0 += 4) {
            float ctile[16] __attribute__((aligned(64))) = {0};

            for (int k0 = 0; k0 < k; k0 += 4) {
                float atile[16] __attribute__((aligned(64))) = {0};
                float btile[16] __attribute__((aligned(64))) = {0};

                for (int r = 0; r < 4; ++r) {
                    for (int q = 0; q < 4; ++q) {
                        if (i0 + r < m && k0 + q < k) {
                            atile[r * 4 + q] =
                                ztt_matrix_get(a, lda, order, ta, i0 + r, k0 + q);
                        }
                        if (k0 + r < k && j0 + q < n) {
                            btile[r * 4 + q] =
                                ztt_matrix_get(b, ldb, order, tb, k0 + r, j0 + q);
                        }
                    }
                }

                ztt_gemm4x4_add_f32(atile, btile, ctile);
            }

            for (int r = 0; r < 4 && i0 + r < m; ++r) {
                for (int q = 0; q < 4 && j0 + q < n; ++q) {
                    float old = 0.0f;
                    if (beta != 0.0f) {
                        old = ztt_matrix_get(c, ldc, order, 0, i0 + r, j0 + q);
                    }
                    float value = alpha * ctile[r * 4 + q] + beta * old;
                    ztt_matrix_set(c, ldc, order, i0 + r, j0 + q, value);
                }
            }
        }
    }
}

#else

static __attribute__((unused)) void ztt_sgemm_f32(
    int order, int trans_a, int trans_b,
    int m, int n, int k,
    float alpha, const float *a, int lda,
    const float *b, int ldb,
    float beta, float *c, int ldc) {
    (void)order; (void)trans_a; (void)trans_b;
    (void)m; (void)n; (void)k;
    (void)alpha; (void)a; (void)lda;
    (void)b; (void)ldb;
    (void)beta; (void)c; (void)ldc;
}

#endif

#endif /* ZTT_SGEMM_H */
