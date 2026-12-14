package app.qujing.engine

import kotlin.math.cbrt
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 一个矩形。坐标的单位看上下文：分析结果里是显著性网格的格子，对外的 AI 主体框是 0..1 的比例。 */
data class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double) {
    val width get() = x1 - x0
    val height get() = y1 - y0
}

/** 一个主体：包围框和重心，单位是显著性网格的格子。 */
data class Subject(val bbox: Box, val cx: Double, val cy: Double)

/**
 * 一张图的分析结果。
 *
 * @property w 显著性网格的宽（格子数），[h] 同理
 * @property sp 每个格子的显著性（已减去阈值，背景为 0）
 * @property bbox 主体包围框；有几个分量相近的主体时是它们的并集
 * @property main 最主要的那个主体；比例放不下所有主体时只保它
 * @property diffuse 没有突出的主体（显著区域占了大半张图）
 * @property pw 被分析的图的像素宽，[ph] 同理
 */
class Analysis(
    val w: Int, val h: Int,
    val sp: FloatArray,
    internal val integ: DoubleArray,
    val total: Double,
    val bbox: Box, val cx: Double, val cy: Double,
    val main: Subject?,
    val diffuse: Boolean,
    val pw: Int, val ph: Int,
)

private fun rgb2lab(r: Double, g: Double, b: Double, out: FloatArray, at: Int) {
    fun lin(v0: Double): Double { val v = v0 / 255.0; return if (v > 0.04045) ((v + 0.055) / 1.055).pow(2.4) else v / 12.92 }
    fun f(v: Double): Double = if (v > 0.008856) cbrt(v) else 7.787 * v + 16.0 / 116.0
    val rl = lin(r); val gl = lin(g); val bl = lin(b)
    val x = f((0.4124 * rl + 0.3576 * gl + 0.1805 * bl) / 0.9505)
    val y = f(0.2126 * rl + 0.7152 * gl + 0.0722 * bl)
    val z = f((0.0193 * rl + 0.1192 * gl + 0.9505 * bl) / 1.089)
    out[at] = (116 * y - 16).toFloat(); out[at + 1] = (500 * (x - y)).toFloat(); out[at + 2] = (200 * (y - z)).toFloat()
}

private class Blob(var m: Double = 0.0, var x0: Int, var y0: Int, var x1: Int = 0, var y1: Int = 0, var sx: Double = 0.0, var sy: Double = 0.0) {
    var raw = 0.0
    var ex = 0.0
    var band = false
}

/**
 * 找主体：把颜色稀有度、中心-周边对比、边缘、成小块的肤色合成一张显著性图，再取其中最强的一块。
 *
 * @param work 已经拉直并裁掉黑边的图
 * @param aiBox 外部给的主体框（比如 Claude 或 ML Kit 给的），坐标是占图片宽高的比例 0..1。给了就以它为准。
 */
fun analyze(work: Pixels, aiBox: Box? = null): Analysis {
    val p = work.scaledToFit(160)
    val w = p.w
    val h = p.h
    val n = w * h
    val q = 10
    val nq = q * q * q
    val idx = IntArray(n)
    val cnt = FloatArray(nq)
    val bcnt = FloatArray(nq)
    val lum = FloatArray(n)
    val skin = FloatArray(n)
    val cL = FloatArray(n); val cA = FloatArray(n); val cB = FloatArray(n)
    val lab = FloatArray(3)
    val bw = max(2, (min(w, h) * 0.07).roundToInt())
    var bt = 0
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        val c = p.argb[i]
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        val bin = min(q - 1, (r * q) shr 8) * q * q + min(q - 1, (g * q) shr 8) * q + min(q - 1, (b * q) shr 8)
        idx[i] = bin; cnt[bin]++
        if (x < bw || y < bw || x >= w - bw || y >= h - bw) { bcnt[bin]++; bt++ }
        lum[i] = 0.299f * r + 0.587f * g + 0.114f * b
        rgb2lab(r.toDouble(), g.toDouble(), b.toDouble(), lab, 0)
        cL[i] = lab[0]; cA[i] = lab[1]; cB[i] = lab[2]
        val m = hypot(hypot(r.toDouble(), g.toDouble()), b.toDouble()).let { if (it == 0.0) 1.0 else it }
        val sd = hypot(hypot(r / m - 0.78, g / m - 0.57), b / m - 0.44)
        val sk = 1 - sd
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val sat = if (mx > 0) (mx - mn).toDouble() / mx else 0.0
        skin[i] = if (sk > 0.8 && lum[i] > 50 && sat > 0.12 && sat < 0.7) ((sk - 0.8) / 0.2).toFloat() else 0f
    }

    // 颜色稀有度：一种颜色和图里其他颜色差得越多、出现得越少，分越高；边框上常见的颜色多半是背景
    val used = (0 until nq).filter { cnt[it] > 0 }
    val labs = FloatArray(used.size * 3)
    for ((k, bin) in used.withIndex()) {
        fun centre(v: Int) = (v + 0.5) * 256.0 / q
        rgb2lab(centre(bin / (q * q)), centre(bin / q % q), centre(bin % q), labs, k * 3)
    }
    val hc = FloatArray(nq)
    var hmax = 1e-9
    for (a in used.indices) {
        var s = 0.0
        for (b in used.indices) {
            s += cnt[used[b]] * hypot(hypot((labs[a * 3] - labs[b * 3]).toDouble(), (labs[a * 3 + 1] - labs[b * 3 + 1]).toDouble()), (labs[a * 3 + 2] - labs[b * 3 + 2]).toDouble())
        }
        hc[used[a]] = s.toFloat()
        if (s > hmax) hmax = s
    }
    for (bin in used) hc[bin] = (hc[bin] / hmax * (1 - 0.65 * min(1.0, (bcnt[bin].toDouble() / bt) / 0.12))).toFloat()

    val edge = FloatArray(n)
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        edge[i] = hypot(lum[i + 1] - lum[i - 1], lum[i + w] - lum[i - w])
    }
    val e98 = edge.copyOf().also { it.sort() }[floor(n * 0.98).toInt()].let { if (it > 0f) it else 1f }

    // 中心-周边对比：一小块和它周围一大片的颜色差。帆船、人物这类「跳出来」的东西分数高，平滑的天空渐变分数低
    val big = max(w, h)
    val r1 = max(1, (big * 0.012).roundToInt())
    val r2 = (big * 0.1).roundToInt()
    val r3 = (big * 0.26).roundToInt()
    val l1 = boxBlur(cL, w, h, r1); val a1 = boxBlur(cA, w, h, r1); val b1 = boxBlur(cB, w, h, r1)
    val l2 = boxBlur(cL, w, h, r2); val a2 = boxBlur(cA, w, h, r2); val b2 = boxBlur(cB, w, h, r2)
    val l3 = boxBlur(cL, w, h, r3); val a3 = boxBlur(cA, w, h, r3); val b3 = boxBlur(cB, w, h, r3)
    val cs = FloatArray(n)
    var cmax = 1e-9f
    for (i in 0 until n) {
        cs[i] = 0.5f * hypot(hypot(l1[i] - l2[i], a1[i] - a2[i]), b1[i] - b2[i]) + 0.5f * hypot(hypot(l1[i] - l3[i], a1[i] - a3[i]), b1[i] - b3[i])
        if (cs[i] > cmax) cmax = cs[i]
    }

    // 肤色只在成小块出现时才算数（脸、手）；整片暖色（晚霞、木桌）会被自己的周边均值抵消
    val skSur = boxBlur(skin, w, h, r2)
    var skFrac = 0
    for (i in 0 until n) { if (skin[i] > 0) skFrac++; skin[i] = max(0f, skin[i] - skSur[i]) }
    val skW = (0.3 * clampD(1 - (skFrac.toDouble() / n - 0.04) / 0.12, 0.0, 1.0)).toFloat()

    var s = FloatArray(n)
    for (i in 0 until n) s[i] = 0.6f * cs[i] / cmax + 0.18f * hc[idx[i]] + 0.14f * min(1f, edge[i] / e98) + skW * skin[i]
    val br = max(1, (big * 0.018).roundToInt())
    s = boxBlur(boxBlur(s, w, h, br), w, h, br)
    var smax = 1e-9f
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        val dx = (x + 0.5f) / w * 2 - 1; val dy = (y + 0.5f) / h * 2 - 1
        s[i] *= 1 - 0.28f * (dx * dx + dy * dy) / 2
        if (s[i] > smax) smax = s[i]
    }

    val box = aiBox?.let { Box(it.x0 * w, it.y0 * h, it.x1 * w, it.y1 * h) }
    var mean = 0.0
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        s[i] /= smax
        if (box != null) s[i] = if (x >= box.x0 && x < box.x1 && y >= box.y0 && y < box.y1) 0.55f + 0.45f * s[i] else 0.12f * s[i]
        mean += s[i]
    }
    mean /= n
    var sd = 0.0
    for (i in 0 until n) sd += (s[i] - mean) * (s[i] - mean)
    sd = sqrt(sd / n)
    val thr = (mean + 0.6 * sd).toFloat()
    var sp = FloatArray(n)
    var total = 0.0
    for (i in 0 until n) { sp[i] = max(0f, s[i] - thr); total += sp[i] }
    if (total < 1e-6) { sp = s.copyOf(); total = 0.0; for (v in sp) total += v }

    var cx = 0.0
    var cy = 0.0
    for (y in 0 until h) for (x in 0 until w) { val v = sp[y * w + x]; cx += v * (x + 0.5); cy += v * (y + 0.5) }
    cx /= total; cy /= total

    var bbox: Box
    var main: Subject? = null
    if (box != null) {
        bbox = box; cx = (box.x0 + box.x1) / 2; cy = (box.y0 + box.y1) / 2
    } else {
        // 主体 = 显著性最强的那一块连通区域；分量相近的另一块（比如两个人）一并算进来
        var spMax = 1e-9f
        for (v in sp) if (v > spMax) spMax = v
        fun blobs(t: Float): List<Blob> {
            val mark = IntArray(n)
            val out = ArrayList<Blob>()
            val stack = IntArray(n)
            for (i0 in 0 until n) {
                if (mark[i0] != 0 || sp[i0] < t) continue
                val c = Blob(x0 = w, y0 = h)
                out.add(c)
                val id = out.size
                var top = 0
                mark[i0] = id; stack[top++] = i0
                while (top > 0) {
                    val i = stack[--top]
                    val x = i % w; val y = i / w
                    val v = sp[i]
                    c.m += v; c.sx += v * (x + 0.5); c.sy += v * (y + 0.5)
                    if (x < c.x0) c.x0 = x; if (x > c.x1) c.x1 = x; if (y < c.y0) c.y0 = y; if (y > c.y1) c.y1 = y
                    if (x > 0 && mark[i - 1] == 0 && sp[i - 1] >= t) { mark[i - 1] = id; stack[top++] = i - 1 }
                    if (x < w - 1 && mark[i + 1] == 0 && sp[i + 1] >= t) { mark[i + 1] = id; stack[top++] = i + 1 }
                    if (y > 0 && mark[i - w] == 0 && sp[i - w] >= t) { mark[i - w] = id; stack[top++] = i - w }
                    if (y < h - 1 && mark[i + w] == 0 && sp[i + w] >= t) { mark[i + w] = id; stack[top++] = i + w }
                }
            }
            // 横贯或纵贯整张图的一条带子（地平线、晚霞、地面）是背景结构，不是主体
            for (c in out) {
                val bw2 = c.x1 - c.x0 + 1; val bh2 = c.y1 - c.y0 + 1
                val long = max(bw2, bh2).toDouble() / min(bw2, bh2)
                c.ex = max(bw2.toDouble() / w, bh2.toDouble() / h)
                c.band = c.ex > 0.8 || (c.ex > 0.45 && long > 4.5)
                c.raw = c.m
                if (c.band) c.m *= 0.12
            }
            return out.sortedByDescending { it.m }
        }
        var comps: List<Blob> = emptyList()
        var pad = 0.08
        // 主体和背景带粘在一起时，提高门槛把它们分开
        for (f in floatArrayOf(0.3f, 0.45f, 0.6f, 0.75f)) {
            comps = blobs(f * spMax)
            pad = if (f > 0.3f) 0.3 else 0.08
            if (comps.isNotEmpty() && !comps[0].band) break
        }
        val keep = comps.filterIndexed { k, c -> k == 0 || (!c.band && c.m >= 0.6 * comps[0].m) }
        if (keep.isNotEmpty()) {
            // 门槛提高后圈到的只是主体最亮的核心，往外放一圈才接近它的真实轮廓
            fun grow(b: Box): Box {
                val gx = b.width * pad; val gy = b.height * pad
                return Box(max(0.0, b.x0 - gx), max(0.0, b.y0 - gy), min(w.toDouble(), b.x1 + gx), min(h.toDouble(), b.y1 + gy))
            }
            var m = 0.0; var sx = 0.0; var sy = 0.0
            var x0 = w.toDouble(); var y0 = h.toDouble(); var x1 = 0.0; var y1 = 0.0
            for (c in keep) {
                m += c.raw; sx += c.sx; sy += c.sy
                x0 = min(x0, c.x0.toDouble()); y0 = min(y0, c.y0.toDouble()); x1 = max(x1, c.x1 + 1.0); y1 = max(y1, c.y1 + 1.0)
            }
            bbox = grow(Box(x0, y0, x1, y1)); cx = sx / m; cy = sy / m
            val c0 = keep[0]
            main = Subject(grow(Box(c0.x0.toDouble(), c0.y0.toDouble(), c0.x1 + 1.0, c0.y1 + 1.0)), c0.sx / c0.raw, c0.sy / c0.raw)
        } else {
            bbox = Box(0.0, 0.0, w.toDouble(), h.toDouble())
        }
    }

    val w1 = w + 1
    val integ = DoubleArray(w1 * (h + 1))
    for (y in 0 until h) {
        var row = 0.0
        for (x in 0 until w) { row += sp[y * w + x]; integ[(y + 1) * w1 + x + 1] = integ[y * w1 + x + 1] + row }
    }
    val diffuse = box == null && (bbox.width * bbox.height) / n > 0.5
    return Analysis(w, h, sp, integ, total, bbox, cx, cy, main, diffuse, work.w, work.h)
}
