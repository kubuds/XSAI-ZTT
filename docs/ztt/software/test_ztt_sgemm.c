#include <math.h>
#include <stdio.h>
#include <string.h>
#include "ztt_sgemm.h"

static int is_trans(int t) { return t == ZTT_TRANS || t == ZTT_CONJ_TRANS; }

static int stored_rows(int order, int trans, int rows, int cols) {
    (void)order;
    return is_trans(trans) ? cols : rows;
}
static int stored_cols(int order, int trans, int rows, int cols) {
    (void)order;
    return is_trans(trans) ? rows : cols;
}
static int leading(int order, int trans, int rows, int cols) {
    int sr = stored_rows(order, trans, rows, cols);
    int sc = stored_cols(order, trans, rows, cols);
    return order == ZTT_ORDER_COL_MAJOR ? sr : sc;
}
static float get(const float *m, int ld, int order, int trans, int i, int j) {
    if (order == ZTT_ORDER_COL_MAJOR) return is_trans(trans) ? m[j + i*ld] : m[i + j*ld];
    return is_trans(trans) ? m[j*ld + i] : m[i*ld + j];
}
static void put(float *m, int ld, int order, int trans, int i, int j, float v) {
    int si = is_trans(trans) ? j : i;
    int sj = is_trans(trans) ? i : j;
    if (order == ZTT_ORDER_COL_MAJOR) m[si + sj*ld] = v;
    else m[si*ld + sj] = v;
}
static void fill(float *m, int ld, int order, int trans, int rows, int cols, int seed) {
    for (int j = 0; j < stored_cols(order, trans, rows, cols); ++j)
        for (int i = 0; i < stored_rows(order, trans, rows, cols); ++i)
            put(m, ld, order, trans, i, j, (float)((i*7 + j*13 + seed) % 11 - 5) * 0.25f);
}

int main(void) {
    int tested = 0, failed = 0;
    const int orders[2] = {ZTT_ORDER_COL_MAJOR, ZTT_ORDER_ROW_MAJOR};
    const int transs[2] = {ZTT_NO_TRANS, ZTT_TRANS};
    const float cases[][2] = {{1.0f,1.0f},{2.0f,-1.0f},{0.5f,0.0f},{0.0f,1.0f},{0.0f,0.0f}};
    for (int oi = 0; oi < 2; ++oi) for (int ta = 0; ta < 2; ++ta) for (int tb = 0; tb < 2; ++tb)
    for (int m = 1; m <= 7; ++m) for (int n = 1; n <= 6; ++n) for (int k = 1; k <= 5; ++k)
    for (int ci = 0; ci < 5; ++ci) {
        int order = orders[oi], ta_ = transs[ta], tb_ = transs[tb];
        float alpha = cases[ci][0], beta = cases[ci][1];
        int lda = leading(order, ta_, m, k);
        int ldb = leading(order, tb_, k, n);
        int ldc = leading(order, 0, m, n);
        float A[8*8], B[8*8], C[8*8], C0[8*8];
        fill(A, lda, order, ta_, m, k, 3);
        fill(B, ldb, order, tb_, k, n, 5);
        fill(C, ldc, order, 0, m, n, 7);
        memcpy(C0, C, sizeof C);
        ztt_sgemm_f32(order, ta_, tb_, m, n, k, alpha, A, lda, B, ldb, beta, C, ldc);
        for (int j = 0; j < n; ++j) for (int i = 0; i < m; ++i) {
            double ref = beta * (double)get(C0, ldc, order, 0, i, j);
            for (int q = 0; q < k; ++q)
                ref += (double)alpha * get(A, lda, order, ta_, i, q) * get(B, ldb, order, tb_, q, j);
            float got = get(C, ldc, order, 0, i, j);
            if (fabsf(got - (float)ref) > 1.0e-4f) {
                if (failed < 10)
                    printf("FAIL order=%d ta=%d tb=%d m=%d n=%d k=%d alpha=%.2f beta=%.2f at %d,%d got=%f ref=%f\n",
                           order, ta_, tb_, m, n, k, alpha, beta, i, j, got, (float)ref);
                failed++;
            }
        }
        tested++;
    }
    printf("cases=%d failures=%d\n", tested, failed);
    return failed ? 1 : 0;
}
