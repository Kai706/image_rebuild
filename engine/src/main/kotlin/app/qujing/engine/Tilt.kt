package app.qujing.engine

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * @property angle 画面的倾斜角（度，顺时针为正）。要拉直就把图旋转 -angle。0 表示不需要旋转。
 * @property confidence 这个角度在边缘朝向直方图里有多突出
 * @property span 这个角度上最长的一条直线占画面宽（或高）的比例
 */
data class Tilt(val angle: Double, val confidence: Double, val span: Double)

private const val RAD = Math.PI / 180.0

/** 估计画面歪了多少：统计接近水平、垂直的边缘朝向，并要求确实存在一条长直线。 */
fun estimateTilt(src: Pixels): Tilt {
    val p = src.scaledToFit(420)
    val w = p.w
    val h = p.h
    val n = w * h
    var lum = FloatArray(n)
    for (i in 0 until n) {
        val c = p.argb[i]
        lum[i] = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
    }
    lum = boxBlur(lum, w, h, 1)
    val gx = FloatArray(n)
    val gy = FloatArray(n)
    val mg = FloatArray(n)
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        val a = lum[i - w - 1]; val b = lum[i - w]; val c = lum[i - w + 1]
        val e = lum[i - 1]; val f = lum[i + 1]
        val pp = lum[i + w - 1]; val q = lum[i + w]; val r = lum[i + w + 1]
        gx[i] = 3 * (c - a) + 10 * (f - e) + 3 * (r - pp)
        gy[i] = 3 * (pp - a) + 10 * (q - b) + 3 * (r - c)
        mg[i] = hypot(gx[i], gy[i])
    }
    val sorted = mg.copyOf().also { it.sort() }
    val thr = max(sorted[floor(n * 0.86).toInt()], 0.12f * sorted[floor(n * 0.995).toInt()])

    // 1. 边缘朝向直方图：只看离水平/垂直 ±15° 以内的
    val range = 15.0
    val step = 0.2
    val nb = Math.round(2 * range / step).toInt() + 1
    val hist = DoubleArray(nb)
    for (i in 0 until n) {
        if (mg[i] <= thr) continue
        val phi = atan2(gy[i].toDouble(), gx[i].toDouble()) / RAD
        val q = floor(phi / 90 + 0.5).toInt()
        val dl = phi - 90 * q
        if (abs(dl) > range) continue
        val wgt = mg[i] * (if (q and 1 != 0) 1.0 else 0.6)   // 水平线（地平线）比垂直线更可信
        val pos = (dl + range) / step
        val b0 = floor(pos).toInt()
        val fr = pos - b0
        hist[b0] += wgt * (1 - fr)
        if (b0 + 1 < nb) hist[b0 + 1] += wgt * fr
    }
    val ker = doubleArrayOf(0.06, 0.24, 0.4, 0.24, 0.06)
    val sm = DoubleArray(nb)
    for (i in 0 until nb) for (k in -2..2) sm[i] += hist[clampI(i + k, 0, nb - 1)] * ker[k + 2]
    var pk = 0
    for (i in 1 until nb) if (sm[i] > sm[pk]) pk = i
    val med = sm.copyOf().also { it.sort() }[nb shr 1]
    val conf = sm[pk] / (med + 1e-9)
    var sw = 0.0
    var sa = 0.0
    for (i in max(0, pk - 4)..min(nb - 1, pk + 4)) { sw += sm[i]; sa += sm[i] * (i * step - range) }
    var angle = if (sw > 0) sa / sw else 0.0

    // 2. 在这个角度上要真有一条长直线（地平线、墙角、门框）才值得旋转；局部的斜纹（桌布、书本）不算
    val ca = cos(angle * RAD)
    val sn = sin(angle * RAD)
    val bw = 3
    val off = w + h
    val nr = ceil(2.0 * off / bw).toInt() + 3
    val tw = 2 * off + 2
    val covH = BooleanArray(nr * tw)
    val covV = BooleanArray(nr * tw)
    val cntH = IntArray(nr)
    val cntV = IntArray(nr)
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        if (mg[i] <= thr) continue
        val phi = atan2(gy[i].toDouble(), gx[i].toDouble()) / RAD
        val q = floor(phi / 90 + 0.5).toInt()
        if (abs(phi - 90 * q - angle) > 1.2) continue
        val along = x * ca + y * sn
        val across = y * ca - x * sn
        val hz = q and 1 != 0
        val rho = if (hz) across else along
        val t = floor((if (hz) along else across) + off).toInt()
        val b = floor((rho + off) / bw).toInt()
        val cov = if (hz) covH else covV
        val cnt = if (hz) cntH else cntV
        for (k in 0..1) {
            val j = (b + k) * tw + t
            if (j in cov.indices && !cov[j]) { cov[j] = true; cnt[b + k]++ }
        }
    }
    var span = 0.0
    var bestBin = -1
    var bestHz = true
    for (b in 0 until nr) {
        if (cntH[b].toDouble() / w > span) { span = cntH[b].toDouble() / w; bestBin = b; bestHz = true }
        if (cntV[b].toDouble() / h > span) { span = cntV[b].toDouble() / h; bestBin = b; bestHz = false }
    }

    // 3. 用最长那条线上的点做一次直线拟合，把角度修得更准
    if (bestBin >= 0) {
        var w0 = 0.0; var sp = 0.0; var sq = 0.0; var spp = 0.0; var spq = 0.0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            if (mg[i] <= thr) continue
            val phi = atan2(gy[i].toDouble(), gx[i].toDouble()) / RAD
            val q = floor(phi / 90 + 0.5).toInt()
            if ((q and 1 != 0) != bestHz || abs(phi - 90 * q - angle) > 1.2) continue
            val rho = if (bestHz) y * ca - x * sn else x * ca + y * sn
            val b = floor((rho + off) / bw).toInt()
            if (b != bestBin && b + 1 != bestBin) continue
            val pv = (if (bestHz) x else y).toDouble()
            val qv = (if (bestHz) y else x).toDouble()
            val g2 = mg[i].toDouble()
            w0 += g2; sp += g2 * pv; sq += g2 * qv; spp += g2 * pv * pv; spq += g2 * pv * qv
        }
        val den = w0 * spp - sp * sp
        if (den > 1e-6) {
            val slope = (w0 * spq - sp * sq) / den
            val fit = (if (bestHz) 1 else -1) * atan(slope) / RAD
            if (abs(fit - angle) < 1) angle = fit
        }
    }
    if (conf < 3 || span < 0.45 || abs(angle) < 0.35 || abs(angle) > 12) angle = 0.0
    return Tilt(angle, conf, span)
}
