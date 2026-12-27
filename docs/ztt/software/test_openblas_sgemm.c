#include <math.h>
#include <stdio.h>
#include <string.h>
#include "cblas.h"
static int is_trans(int t){return t==CblasTrans||t==CblasConjTrans;}
static int stored_rows(int t,int rows,int cols){return is_trans(t)?cols:rows;}
static int stored_cols(int t,int rows,int cols){return is_trans(t)?rows:cols;}
static int leading(int order,int t,int rows,int cols){return order==CblasColMajor?stored_rows(t,rows,cols):stored_cols(t,rows,cols);}
static float get(const float*m,int ld,int order,int trans,int i,int j){if(order==CblasColMajor)return is_trans(trans)?m[j+i*ld]:m[i+j*ld];return is_trans(trans)?m[j*ld+i]:m[i*ld+j];}
static void put(float*m,int ld,int order,int trans,int i,int j,float v){int si=is_trans(trans)?j:i,sj=is_trans(trans)?i:j;if(order==CblasColMajor)m[si+sj*ld]=v;else m[si*ld+sj]=v;}
static void fill(float*m,int ld,int order,int trans,int rows,int cols,int seed){for(int j=0;j<stored_cols(trans,rows,cols);++j)for(int i=0;i<stored_rows(trans,rows,cols);++i)put(m,ld,order,trans,i,j,(float)((i*7+j*13+seed)%11-5)*0.25f);}
int main(void){
  int tested=0,failed=0;
  const int orders[2]={CblasColMajor,CblasRowMajor}, transs[2]={CblasNoTrans,CblasTrans};
  const float cases[][2]={{1,1},{2,-1},{0.5f,0},{0,1},{0,0}};
  for(int oi=0;oi<2;oi++)for(int ta=0;ta<2;ta++)for(int tb=0;tb<2;tb++)
  for(int m=1;m<=7;m++)for(int n=1;n<=6;n++)for(int k=1;k<=5;k++)for(int ci=0;ci<5;ci++){
    int order=orders[oi],ta_=transs[ta],tb_=transs[tb]; float alpha=cases[ci][0],beta=cases[ci][1];
    int lda=leading(order,ta_,m,k),ldb=leading(order,tb_,k,n),ldc=leading(order,CblasNoTrans,m,n);
    float A[64]={0},B[64]={0},C[64]={0},C0[64];
    fill(A,lda,order,ta_,m,k,3); fill(B,ldb,order,tb_,k,n,5); fill(C,ldc,order,CblasNoTrans,m,n,7); memcpy(C0,C,sizeof C);
    cblas_sgemm((enum CBLAS_ORDER)order,(enum CBLAS_TRANSPOSE)ta_,(enum CBLAS_TRANSPOSE)tb_,m,n,k,alpha,A,lda,B,ldb,beta,C,ldc);
    for(int j=0;j<n;j++)for(int i=0;i<m;i++){
      double ref=beta*(double)get(C0,ldc,order,CblasNoTrans,i,j);
      for(int q=0;q<k;q++) ref += (double)alpha*get(A,lda,order,ta_,i,q)*get(B,ldb,order,tb_,q,j);
      float got=get(C,ldc,order,CblasNoTrans,i,j);
      if(fabsf(got-(float)ref)>1e-4f){ if(failed<10)printf("FAIL o=%d ta=%d tb=%d m=%d n=%d k=%d a=%.2f b=%.2f i=%d j=%d got=%f ref=%f\n",order,ta_,tb_,m,n,k,alpha,beta,i,j,got,(float)ref); failed++; }
    }
    tested++;
  }
  printf("cases=%d failures=%d\n",tested,failed); return failed?1:0;
}
