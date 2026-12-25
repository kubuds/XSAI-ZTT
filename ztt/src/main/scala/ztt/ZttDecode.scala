// Copyright (c) 2026 Futaba KUBUDS
// Generated from riscv/riscv-attached-matrix-extension v0.6 (8d27acd).
// Do not edit by hand; regenerate with ztt/scripts/gen_ztt_decode.py.
package ztt
import chisel3._
import chisel3.util._
object ZttOp {
  val ameAcquire: UInt = 0.U(8.W)
  val ameRelease: UInt = 1.U(8.W)
  val agettyp: UInt = 2.U(8.W)
  val asettyp: UInt = 3.U(8.W)
  val mgettyp: UInt = 4.U(8.W)
  val msettyp: UInt = 5.U(8.W)
  val mabsEw: UInt = 6.U(8.W)
  val mabsdiffEw: UInt = 7.U(8.W)
  val mabsdiffEwX: UInt = 8.U(8.W)
  val maddEw: UInt = 9.U(8.W)
  val maddEwX: UInt = 10.U(8.W)
  val mfrintmEw: UInt = 11.U(8.W)
  val mfrintnEw: UInt = 12.U(8.W)
  val mfrintpEw: UInt = 13.U(8.W)
  val mfrintzEw: UInt = 14.U(8.W)
  val mhdiffEw: UInt = 15.U(8.W)
  val mhdiffEwX: UInt = 16.U(8.W)
  val mmaxEw: UInt = 17.U(8.W)
  val mmaxEwX: UInt = 18.U(8.W)
  val mmeanEw: UInt = 19.U(8.W)
  val mmeanEwX: UInt = 20.U(8.W)
  val mminEw: UInt = 21.U(8.W)
  val mminEwX: UInt = 22.U(8.W)
  val mmulEw: UInt = 23.U(8.W)
  val mmulEwX: UInt = 24.U(8.W)
  val mmulaccEw: UInt = 25.U(8.W)
  val mmulaccEwX: UInt = 26.U(8.W)
  val mmulaccnegEw: UInt = 27.U(8.W)
  val mmulaccnegEwX: UInt = 28.U(8.W)
  val mmuladdEw: UInt = 29.U(8.W)
  val mmuladdEwX: UInt = 30.U(8.W)
  val mmulnegEw: UInt = 31.U(8.W)
  val mmulnegEwX: UInt = 32.U(8.W)
  val mmulsubEw: UInt = 33.U(8.W)
  val mmulsubEwX: UInt = 34.U(8.W)
  val msubEw: UInt = 35.U(8.W)
  val msubEwX: UInt = 36.U(8.W)
  val mandEw: UInt = 37.U(8.W)
  val mandEwX: UInt = 38.U(8.W)
  val mandnotEw: UInt = 39.U(8.W)
  val mandnotEwX: UInt = 40.U(8.W)
  val morEw: UInt = 41.U(8.W)
  val morEwX: UInt = 42.U(8.W)
  val mornotEw: UInt = 43.U(8.W)
  val mornotEwX: UInt = 44.U(8.W)
  val msllEw: UInt = 45.U(8.W)
  val msllEwX: UInt = 46.U(8.W)
  val msraEw: UInt = 47.U(8.W)
  val msraEwX: UInt = 48.U(8.W)
  val msrlEw: UInt = 49.U(8.W)
  val msrlEwX: UInt = 50.U(8.W)
  val mxorEw: UInt = 51.U(8.W)
  val mxorEwX: UInt = 52.U(8.W)
  val mcmovgeEw: UInt = 53.U(8.W)
  val mcmovltEw: UInt = 54.U(8.W)
  val mcmpgeEw: UInt = 55.U(8.W)
  val mcmpgeEwX: UInt = 56.U(8.W)
  val mcmpltEw: UInt = 57.U(8.W)
  val mcmpltEwX: UInt = 58.U(8.W)
  val mselgeEw: UInt = 59.U(8.W)
  val mselltEw: UInt = 60.U(8.W)
  val mcolbcastEwX: UInt = 61.U(8.W)
  val mcolgatherEw: UInt = 62.U(8.W)
  val mcolscataddEw: UInt = 63.U(8.W)
  val mcolscatmaxEw: UInt = 64.U(8.W)
  val mcolshiftEwX: UInt = 65.U(8.W)
  val mcolunzipEw: UInt = 66.U(8.W)
  val mcolzipEw: UInt = 67.U(8.W)
  val mrowbcastEwX: UInt = 68.U(8.W)
  val mrowgatherEw: UInt = 69.U(8.W)
  val mrowscataddEw: UInt = 70.U(8.W)
  val mrowscatmaxEw: UInt = 71.U(8.W)
  val mrowshiftEwX: UInt = 72.U(8.W)
  val mrowunzipEw: UInt = 73.U(8.W)
  val mrowzipEw: UInt = 74.U(8.W)
  val mbcastMX: UInt = 75.U(8.W)
  val mconvEw: UInt = 76.U(8.W)
  val mmove8MX: UInt = 77.U(8.W)
  val mmove16MX: UInt = 78.U(8.W)
  val mmove32MX: UInt = 79.U(8.W)
  val mmove64MX: UInt = 80.U(8.W)
  val mmove8XM: UInt = 81.U(8.W)
  val mmove16XM: UInt = 82.U(8.W)
  val mmove32XM: UInt = 83.U(8.W)
  val mmove64XM: UInt = 84.U(8.W)
  val mpackEwX: UInt = 85.U(8.W)
  val munpackEwX: UInt = 86.U(8.W)
  val mcosEw: UInt = 87.U(8.W)
  val mexp2Ew: UInt = 88.U(8.W)
  val mldexpEw: UInt = 89.U(8.W)
  val mldexpEwX: UInt = 90.U(8.W)
  val mldexpaccEw: UInt = 91.U(8.W)
  val mldexpaccEwX: UInt = 92.U(8.W)
  val mlog2Ew: UInt = 93.U(8.W)
  val mlog2subEw: UInt = 94.U(8.W)
  val mlog2subEwX: UInt = 95.U(8.W)
  val mrdexpEw: UInt = 96.U(8.W)
  val mrdexpaccEw: UInt = 97.U(8.W)
  val mrecEw: UInt = 98.U(8.W)
  val mrsqrtEw: UInt = 99.U(8.W)
  val msinEw: UInt = 100.U(8.W)
  val msqrtEw: UInt = 101.U(8.W)
  val msublog2Ew: UInt = 102.U(8.W)
  val msublog2EwX: UInt = 103.U(8.W)
  val mtanhEw: UInt = 104.U(8.W)
  val mls1r: UInt = 105.U(8.W)
  val mlsCm: UInt = 106.U(8.W)
  val mlsRm: UInt = 107.U(8.W)
  val mlsSt: UInt = 108.U(8.W)
  val mlsTst: UInt = 109.U(8.W)
  val mss1r: UInt = 110.U(8.W)
  val mssCm: UInt = 111.U(8.W)
  val mssRm: UInt = 112.U(8.W)
  val mssSt: UInt = 113.U(8.W)
  val mssTst: UInt = 114.U(8.W)
  val mcolidEw: UInt = 115.U(8.W)
  val mmovAM: UInt = 116.U(8.W)
  val mmovMA: UInt = 117.U(8.W)
  val mmovMM: UInt = 118.U(8.W)
  val mrowidEw: UInt = 119.U(8.W)
  val mzero2dAcc: UInt = 120.U(8.W)
  val mzero2dM: UInt = 121.U(8.W)
  val mmulacc2d: UInt = 122.U(8.W)
  val mmulaccneg2d: UInt = 123.U(8.W)
  val mmulatacc2d: UInt = 124.U(8.W)
  val mmulataccneg2d: UInt = 125.U(8.W)
  val mmulbtacc2d: UInt = 126.U(8.W)
  val mmulbtaccneg2d: UInt = 127.U(8.W)
  val mprefixaddCol: UInt = 128.U(8.W)
  val mprefixaddRow: UInt = 129.U(8.W)
  val mprefixmaxCol: UInt = 130.U(8.W)
  val mprefixmaxRow: UInt = 131.U(8.W)
  val mreduceaddCol: UInt = 132.U(8.W)
  val mreduceaddRow: UInt = 133.U(8.W)
  val mreducemaxCol: UInt = 134.U(8.W)
  val mreducemaxRow: UInt = 135.U(8.W)
  val mreduceminCol: UInt = 136.U(8.W)
  val mreduceminRow: UInt = 137.U(8.W)
  val count: Int = 138
  val names: Seq[String] = Seq(
    "ame.acquire",
    "ame.release",
    "agettyp",
    "asettyp",
    "mgettyp",
    "msettyp",
    "mabs.ew",
    "mabsdiff.ew",
    "mabsdiff.ew.x",
    "madd.ew",
    "madd.ew.x",
    "mfrintm.ew",
    "mfrintn.ew",
    "mfrintp.ew",
    "mfrintz.ew",
    "mhdiff.ew",
    "mhdiff.ew.x",
    "mmax.ew",
    "mmax.ew.x",
    "mmean.ew",
    "mmean.ew.x",
    "mmin.ew",
    "mmin.ew.x",
    "mmul.ew",
    "mmul.ew.x",
    "mmulacc.ew",
    "mmulacc.ew.x",
    "mmulaccneg.ew",
    "mmulaccneg.ew.x",
    "mmuladd.ew",
    "mmuladd.ew.x",
    "mmulneg.ew",
    "mmulneg.ew.x",
    "mmulsub.ew",
    "mmulsub.ew.x",
    "msub.ew",
    "msub.ew.x",
    "mand.ew",
    "mand.ew.x",
    "mandnot.ew",
    "mandnot.ew.x",
    "mor.ew",
    "mor.ew.x",
    "mornot.ew",
    "mornot.ew.x",
    "msll.ew",
    "msll.ew.x",
    "msra.ew",
    "msra.ew.x",
    "msrl.ew",
    "msrl.ew.x",
    "mxor.ew",
    "mxor.ew.x",
    "mcmovge.ew",
    "mcmovlt.ew",
    "mcmpge.ew",
    "mcmpge.ew.x",
    "mcmplt.ew",
    "mcmplt.ew.x",
    "mselge.ew",
    "msellt.ew",
    "mcolbcast.ew.x",
    "mcolgather.ew",
    "mcolscatadd.ew",
    "mcolscatmax.ew",
    "mcolshift.ew.x",
    "mcolunzip.ew",
    "mcolzip.ew",
    "mrowbcast.ew.x",
    "mrowgather.ew",
    "mrowscatadd.ew",
    "mrowscatmax.ew",
    "mrowshift.ew.x",
    "mrowunzip.ew",
    "mrowzip.ew",
    "mbcast.m.x",
    "mconv.ew",
    "mmove8.m.x",
    "mmove16.m.x",
    "mmove32.m.x",
    "mmove64.m.x",
    "mmove8.x.m",
    "mmove16.x.m",
    "mmove32.x.m",
    "mmove64.x.m",
    "mpack.ew.x",
    "munpack.ew.x",
    "mcos.ew",
    "mexp2.ew",
    "mldexp.ew",
    "mldexp.ew.x",
    "mldexpacc.ew",
    "mldexpacc.ew.x",
    "mlog2.ew",
    "mlog2sub.ew",
    "mlog2sub.ew.x",
    "mrdexp.ew",
    "mrdexpacc.ew",
    "mrec.ew",
    "mrsqrt.ew",
    "msin.ew",
    "msqrt.ew",
    "msublog2.ew",
    "msublog2.ew.x",
    "mtanh.ew",
    "mls.1r",
    "mls.cm",
    "mls.rm",
    "mls.st",
    "mls.tst",
    "mss.1r",
    "mss.cm",
    "mss.rm",
    "mss.st",
    "mss.tst",
    "mcolid.ew",
    "mmov.a.m",
    "mmov.m.a",
    "mmov.m.m",
    "mrowid.ew",
    "mzero.2d.acc",
    "mzero.2d.m",
    "mmulacc.2d",
    "mmulaccneg.2d",
    "mmulatacc.2d",
    "mmulataccneg.2d",
    "mmulbtacc.2d",
    "mmulbtaccneg.2d",
    "mprefixadd.col",
    "mprefixadd.row",
    "mprefixmax.col",
    "mprefixmax.row",
    "mreduceadd.col",
    "mreduceadd.row",
    "mreducemax.col",
    "mreducemax.row",
    "mreducemin.col",
    "mreducemin.row",
  )
}
object ZttDecode {
  case class Entry(name: String, op: Int, mask: BigInt, value: BigInt, fmt: Int)
  // fmt: 0 = R3, 1 = R2, 2 = R1
  val entries: Seq[Entry] = Seq(
    Entry("ame.acquire", 0, BigInt("fff0707f", 16), BigInt("a490002b", 16), 1),
    Entry("ame.release", 1, BigInt("fff0707f", 16), BigInt("a4a0002b", 16), 1),
    Entry("agettyp", 2, BigInt("fff0707f", 16), BigInt("a200002b", 16), 1),
    Entry("asettyp", 3, BigInt("fff0707f", 16), BigInt("a210002b", 16), 1),
    Entry("mgettyp", 4, BigInt("fff0707f", 16), BigInt("a220002b", 16), 1),
    Entry("msettyp", 5, BigInt("fff0707f", 16), BigInt("a230002b", 16), 1),
    Entry("mabs.ew", 6, BigInt("fff0707f", 16), BigInt("a240002b", 16), 1),
    Entry("mabsdiff.ew", 7, BigInt("fe00707f", 16), BigInt("0000002b", 16), 0),
    Entry("mabsdiff.ew.x", 8, BigInt("fe00707f", 16), BigInt("0200002b", 16), 0),
    Entry("madd.ew", 9, BigInt("fe00707f", 16), BigInt("0400002b", 16), 0),
    Entry("madd.ew.x", 10, BigInt("fe00707f", 16), BigInt("0600002b", 16), 0),
    Entry("mfrintm.ew", 11, BigInt("fff0707f", 16), BigInt("a250002b", 16), 1),
    Entry("mfrintn.ew", 12, BigInt("fff0707f", 16), BigInt("a260002b", 16), 1),
    Entry("mfrintp.ew", 13, BigInt("fff0707f", 16), BigInt("a270002b", 16), 1),
    Entry("mfrintz.ew", 14, BigInt("fff0707f", 16), BigInt("a280002b", 16), 1),
    Entry("mhdiff.ew", 15, BigInt("fe00707f", 16), BigInt("0800002b", 16), 0),
    Entry("mhdiff.ew.x", 16, BigInt("fe00707f", 16), BigInt("0a00002b", 16), 0),
    Entry("mmax.ew", 17, BigInt("fe00707f", 16), BigInt("0c00002b", 16), 0),
    Entry("mmax.ew.x", 18, BigInt("fe00707f", 16), BigInt("0e00002b", 16), 0),
    Entry("mmean.ew", 19, BigInt("fe00707f", 16), BigInt("1000002b", 16), 0),
    Entry("mmean.ew.x", 20, BigInt("fe00707f", 16), BigInt("1200002b", 16), 0),
    Entry("mmin.ew", 21, BigInt("fe00707f", 16), BigInt("1400002b", 16), 0),
    Entry("mmin.ew.x", 22, BigInt("fe00707f", 16), BigInt("1600002b", 16), 0),
    Entry("mmul.ew", 23, BigInt("fe00707f", 16), BigInt("1800002b", 16), 0),
    Entry("mmul.ew.x", 24, BigInt("fe00707f", 16), BigInt("1a00002b", 16), 0),
    Entry("mmulacc.ew", 25, BigInt("fe00707f", 16), BigInt("1c00002b", 16), 0),
    Entry("mmulacc.ew.x", 26, BigInt("fe00707f", 16), BigInt("1e00002b", 16), 0),
    Entry("mmulaccneg.ew", 27, BigInt("fe00707f", 16), BigInt("2000002b", 16), 0),
    Entry("mmulaccneg.ew.x", 28, BigInt("fe00707f", 16), BigInt("2200002b", 16), 0),
    Entry("mmuladd.ew", 29, BigInt("fe00707f", 16), BigInt("2400002b", 16), 0),
    Entry("mmuladd.ew.x", 30, BigInt("fe00707f", 16), BigInt("2600002b", 16), 0),
    Entry("mmulneg.ew", 31, BigInt("fe00707f", 16), BigInt("2800002b", 16), 0),
    Entry("mmulneg.ew.x", 32, BigInt("fe00707f", 16), BigInt("2a00002b", 16), 0),
    Entry("mmulsub.ew", 33, BigInt("fe00707f", 16), BigInt("2c00002b", 16), 0),
    Entry("mmulsub.ew.x", 34, BigInt("fe00707f", 16), BigInt("2e00002b", 16), 0),
    Entry("msub.ew", 35, BigInt("fe00707f", 16), BigInt("3000002b", 16), 0),
    Entry("msub.ew.x", 36, BigInt("fe00707f", 16), BigInt("3200002b", 16), 0),
    Entry("mand.ew", 37, BigInt("fe00707f", 16), BigInt("3400002b", 16), 0),
    Entry("mand.ew.x", 38, BigInt("fe00707f", 16), BigInt("3600002b", 16), 0),
    Entry("mandnot.ew", 39, BigInt("fe00707f", 16), BigInt("3800002b", 16), 0),
    Entry("mandnot.ew.x", 40, BigInt("fe00707f", 16), BigInt("3a00002b", 16), 0),
    Entry("mor.ew", 41, BigInt("fe00707f", 16), BigInt("3c00002b", 16), 0),
    Entry("mor.ew.x", 42, BigInt("fe00707f", 16), BigInt("3e00002b", 16), 0),
    Entry("mornot.ew", 43, BigInt("fe00707f", 16), BigInt("4000002b", 16), 0),
    Entry("mornot.ew.x", 44, BigInt("fe00707f", 16), BigInt("4200002b", 16), 0),
    Entry("msll.ew", 45, BigInt("fe00707f", 16), BigInt("4400002b", 16), 0),
    Entry("msll.ew.x", 46, BigInt("fe00707f", 16), BigInt("4600002b", 16), 0),
    Entry("msra.ew", 47, BigInt("fe00707f", 16), BigInt("4800002b", 16), 0),
    Entry("msra.ew.x", 48, BigInt("fe00707f", 16), BigInt("4a00002b", 16), 0),
    Entry("msrl.ew", 49, BigInt("fe00707f", 16), BigInt("4c00002b", 16), 0),
    Entry("msrl.ew.x", 50, BigInt("fe00707f", 16), BigInt("4e00002b", 16), 0),
    Entry("mxor.ew", 51, BigInt("fe00707f", 16), BigInt("5000002b", 16), 0),
    Entry("mxor.ew.x", 52, BigInt("fe00707f", 16), BigInt("5200002b", 16), 0),
    Entry("mcmovge.ew", 53, BigInt("fe00707f", 16), BigInt("5400002b", 16), 0),
    Entry("mcmovlt.ew", 54, BigInt("fe00707f", 16), BigInt("5600002b", 16), 0),
    Entry("mcmpge.ew", 55, BigInt("fe00707f", 16), BigInt("5800002b", 16), 0),
    Entry("mcmpge.ew.x", 56, BigInt("fe00707f", 16), BigInt("5a00002b", 16), 0),
    Entry("mcmplt.ew", 57, BigInt("fe00707f", 16), BigInt("5c00002b", 16), 0),
    Entry("mcmplt.ew.x", 58, BigInt("fe00707f", 16), BigInt("5e00002b", 16), 0),
    Entry("mselge.ew", 59, BigInt("fe00707f", 16), BigInt("6000002b", 16), 0),
    Entry("msellt.ew", 60, BigInt("fe00707f", 16), BigInt("6200002b", 16), 0),
    Entry("mcolbcast.ew.x", 61, BigInt("fe00707f", 16), BigInt("6400002b", 16), 0),
    Entry("mcolgather.ew", 62, BigInt("fe00707f", 16), BigInt("6600002b", 16), 0),
    Entry("mcolscatadd.ew", 63, BigInt("fe00707f", 16), BigInt("7400002b", 16), 0),
    Entry("mcolscatmax.ew", 64, BigInt("fe00707f", 16), BigInt("7800002b", 16), 0),
    Entry("mcolshift.ew.x", 65, BigInt("fe00707f", 16), BigInt("6800002b", 16), 0),
    Entry("mcolunzip.ew", 66, BigInt("fe00707f", 16), BigInt("c200002b", 16), 0),
    Entry("mcolzip.ew", 67, BigInt("fe00707f", 16), BigInt("c400002b", 16), 0),
    Entry("mrowbcast.ew.x", 68, BigInt("fe00707f", 16), BigInt("6a00002b", 16), 0),
    Entry("mrowgather.ew", 69, BigInt("fe00707f", 16), BigInt("6c00002b", 16), 0),
    Entry("mrowscatadd.ew", 70, BigInt("fe00707f", 16), BigInt("7200002b", 16), 0),
    Entry("mrowscatmax.ew", 71, BigInt("fe00707f", 16), BigInt("7600002b", 16), 0),
    Entry("mrowshift.ew.x", 72, BigInt("fe00707f", 16), BigInt("6e00002b", 16), 0),
    Entry("mrowunzip.ew", 73, BigInt("fe00707f", 16), BigInt("c600002b", 16), 0),
    Entry("mrowzip.ew", 74, BigInt("fe00707f", 16), BigInt("7000002b", 16), 0),
    Entry("mbcast.m.x", 75, BigInt("fe00707f", 16), BigInt("b000002b", 16), 0),
    Entry("mconv.ew", 76, BigInt("fff0707f", 16), BigInt("a2d0002b", 16), 1),
    Entry("mmove8.m.x", 77, BigInt("fe00707f", 16), BigInt("b200002b", 16), 0),
    Entry("mmove16.m.x", 78, BigInt("fe00707f", 16), BigInt("b400002b", 16), 0),
    Entry("mmove32.m.x", 79, BigInt("fe00707f", 16), BigInt("b600002b", 16), 0),
    Entry("mmove64.m.x", 80, BigInt("fe00707f", 16), BigInt("b800002b", 16), 0),
    Entry("mmove8.x.m", 81, BigInt("fe00707f", 16), BigInt("ba00002b", 16), 0),
    Entry("mmove16.x.m", 82, BigInt("fe00707f", 16), BigInt("bc00002b", 16), 0),
    Entry("mmove32.x.m", 83, BigInt("fe00707f", 16), BigInt("be00002b", 16), 0),
    Entry("mmove64.x.m", 84, BigInt("fe00707f", 16), BigInt("c000002b", 16), 0),
    Entry("mpack.ew.x", 85, BigInt("fe00707f", 16), BigInt("7a00002b", 16), 0),
    Entry("munpack.ew.x", 86, BigInt("fe00707f", 16), BigInt("7c00002b", 16), 0),
    Entry("mcos.ew", 87, BigInt("fff0707f", 16), BigInt("a2e0002b", 16), 1),
    Entry("mexp2.ew", 88, BigInt("fff0707f", 16), BigInt("a2f0002b", 16), 1),
    Entry("mldexp.ew", 89, BigInt("fe00707f", 16), BigInt("7e00002b", 16), 0),
    Entry("mldexp.ew.x", 90, BigInt("fe00707f", 16), BigInt("8000002b", 16), 0),
    Entry("mldexpacc.ew", 91, BigInt("fe00707f", 16), BigInt("8200002b", 16), 0),
    Entry("mldexpacc.ew.x", 92, BigInt("fe00707f", 16), BigInt("8400002b", 16), 0),
    Entry("mlog2.ew", 93, BigInt("fff0707f", 16), BigInt("a300002b", 16), 1),
    Entry("mlog2sub.ew", 94, BigInt("fe00707f", 16), BigInt("8600002b", 16), 0),
    Entry("mlog2sub.ew.x", 95, BigInt("fe00707f", 16), BigInt("8800002b", 16), 0),
    Entry("mrdexp.ew", 96, BigInt("fe00707f", 16), BigInt("8a00002b", 16), 0),
    Entry("mrdexpacc.ew", 97, BigInt("fe00707f", 16), BigInt("8c00002b", 16), 0),
    Entry("mrec.ew", 98, BigInt("fff0707f", 16), BigInt("a310002b", 16), 1),
    Entry("mrsqrt.ew", 99, BigInt("fff0707f", 16), BigInt("a320002b", 16), 1),
    Entry("msin.ew", 100, BigInt("fff0707f", 16), BigInt("a330002b", 16), 1),
    Entry("msqrt.ew", 101, BigInt("fff0707f", 16), BigInt("a340002b", 16), 1),
    Entry("msublog2.ew", 102, BigInt("fe00707f", 16), BigInt("8e00002b", 16), 0),
    Entry("msublog2.ew.x", 103, BigInt("fe00707f", 16), BigInt("9000002b", 16), 0),
    Entry("mtanh.ew", 104, BigInt("fff0707f", 16), BigInt("a350002b", 16), 1),
    Entry("mls.1r", 105, BigInt("fff0707f", 16), BigInt("a360002b", 16), 1),
    Entry("mls.cm", 106, BigInt("fff0707f", 16), BigInt("a370002b", 16), 1),
    Entry("mls.rm", 107, BigInt("fff0707f", 16), BigInt("a380002b", 16), 1),
    Entry("mls.st", 108, BigInt("fe00707f", 16), BigInt("a800002b", 16), 0),
    Entry("mls.tst", 109, BigInt("fe00707f", 16), BigInt("aa00002b", 16), 0),
    Entry("mss.1r", 110, BigInt("fff0707f", 16), BigInt("a390002b", 16), 1),
    Entry("mss.cm", 111, BigInt("fff0707f", 16), BigInt("a3a0002b", 16), 1),
    Entry("mss.rm", 112, BigInt("fff0707f", 16), BigInt("a3b0002b", 16), 1),
    Entry("mss.st", 113, BigInt("fe00707f", 16), BigInt("ac00002b", 16), 0),
    Entry("mss.tst", 114, BigInt("fe00707f", 16), BigInt("ae00002b", 16), 0),
    Entry("mcolid.ew", 115, BigInt("fffff07f", 16), BigInt("a601002b", 16), 2),
    Entry("mmov.a.m", 116, BigInt("fff0707f", 16), BigInt("a3d0002b", 16), 1),
    Entry("mmov.m.a", 117, BigInt("fff0707f", 16), BigInt("a3c0002b", 16), 1),
    Entry("mmov.m.m", 118, BigInt("fff0707f", 16), BigInt("a3e0002b", 16), 1),
    Entry("mrowid.ew", 119, BigInt("fffff07f", 16), BigInt("a601802b", 16), 2),
    Entry("mzero.2d.acc", 120, BigInt("fffff07f", 16), BigInt("a600002b", 16), 2),
    Entry("mzero.2d.m", 121, BigInt("fffff07f", 16), BigInt("a600802b", 16), 2),
    Entry("mmulacc.2d", 122, BigInt("fe00707f", 16), BigInt("9400002b", 16), 0),
    Entry("mmulaccneg.2d", 123, BigInt("fe00707f", 16), BigInt("9600002b", 16), 0),
    Entry("mmulatacc.2d", 124, BigInt("fe00707f", 16), BigInt("9a00002b", 16), 0),
    Entry("mmulataccneg.2d", 125, BigInt("fe00707f", 16), BigInt("9c00002b", 16), 0),
    Entry("mmulbtacc.2d", 126, BigInt("fe00707f", 16), BigInt("9e00002b", 16), 0),
    Entry("mmulbtaccneg.2d", 127, BigInt("fe00707f", 16), BigInt("a000002b", 16), 0),
    Entry("mprefixadd.col", 128, BigInt("fff0707f", 16), BigInt("a3f0002b", 16), 1),
    Entry("mprefixadd.row", 129, BigInt("fff0707f", 16), BigInt("a400002b", 16), 1),
    Entry("mprefixmax.col", 130, BigInt("fff0707f", 16), BigInt("a410002b", 16), 1),
    Entry("mprefixmax.row", 131, BigInt("fff0707f", 16), BigInt("a420002b", 16), 1),
    Entry("mreduceadd.col", 132, BigInt("fff0707f", 16), BigInt("a430002b", 16), 1),
    Entry("mreduceadd.row", 133, BigInt("fff0707f", 16), BigInt("a440002b", 16), 1),
    Entry("mreducemax.col", 134, BigInt("fff0707f", 16), BigInt("a450002b", 16), 1),
    Entry("mreducemax.row", 135, BigInt("fff0707f", 16), BigInt("a460002b", 16), 1),
    Entry("mreducemin.col", 136, BigInt("fff0707f", 16), BigInt("a470002b", 16), 1),
    Entry("mreducemin.row", 137, BigInt("fff0707f", 16), BigInt("a480002b", 16), 1),
  )
  val byName: Map[String, Entry] = entries.map(e => e.name -> e).toMap
}
