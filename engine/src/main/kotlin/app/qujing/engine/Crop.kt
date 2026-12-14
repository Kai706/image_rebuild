package app.qujing.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Rule(val label: String) {
    AUTO("自动"), THIRDS("三分法"), GOLDEN("黄金分割"), CENTER("居中")
}

/**
 * 一个裁剪框。x、y、w、h 都是占「拉直并裁掉黑边后的图」宽高的比例（0..1）。
 *
 * @property auto 是算法给的（true）还是用户拖过的（false）
 * @property rule 实际用上的构图方式（不会是 AUTO）
 * @property text 给人看的一句说明
 */
data class Crop(val x: Double, val y: Double, val w: Double, val h: Double, val auto: Boolean, val rule: Rule, val text: String)

private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

private fun describe(rule: Rule, u: Double, v: Double, diffuse: Boolean): String {
    if (diffuse) return "没有突出的主体，保留最大画面"
    val hx = if (u < 0.42) "左" else if (u > 0.58) "右" else ""
    val vy = if (v < 0.42) "上" else if (v > 0.58) "下" else ""
    if (hx.isEmpty() && vy.isEmpty()) return "主体在画面中央"
    if (rule == Rule.CENTER) return "主体偏$hx$vy，这个比例放不到正中"
    val nm = if (rule == Rule.GOLDEN) "黄金分割" else "三分"
    if (hx.isNotEmpty() && vy.isNotEmpty()) return "主体在$hx$vy${nm}点"
    return if (hx.isNotEmpty()) "主体在${hx}侧${nm}线" else "主体在${vy}方${nm}线"
}

/**
 * 在所有候选裁剪框里打分，挑最好的一个。
 *
 * @param aspect 目标宽高比（宽 / 高）；null 表示保持原图比例
 * @param tight 松紧，0 = 尽量保留画面，1 = 尽量贴紧主体
 * @param aiRule 外部（Claude）建议的构图方式，只在 [ruleIn] 是 AUTO 时参考
 */
fun bestCrop(an: Analysis, aspect: Double?, ruleIn: Rule = Rule.AUTO, tight: Double = 0.35, aiRule: Rule? = null): Crop {
    val w = an.w
    val h = an.h
    val pw = an.pw.toDouble()
    val ph = an.ph.toDouble()
    val w1 = w + 1
    val a = aspect ?: (pw / ph)
    val mW = min(1.0, ph * a / pw)
    val mH = mW * pw / (a * ph)

    // 几个主体放不进这个比例时，只保最主要的那一个，不要每个都切一半
    val fits = an.bbox.width / w <= mW * 0.94 && an.bbox.height / h <= mH * 0.94
    val sBox: Box
    val sCx: Double
    val sCy: Double
    if (!fits && an.main != null) { sBox = an.main.bbox; sCx = an.main.cx; sCy = an.main.cy } else { sBox = an.bbox; sCx = an.cx; sCy = an.cy }
    val bx0 = sBox.x0 / w; val bx1 = sBox.x1 / w; val by0 = sBox.y0 / h; val by1 = sBox.y1 / h
    val bwN = max(1e-3, bx1 - bx0); val bhN = max(1e-3, by1 - by0)
    val cxN = sCx / w; val cyN = sCy / h

    var rule = ruleIn
    if (rule == Rule.AUTO) {
        val fill = max(bwN / mW, bhN / mH)
        rule = if (an.diffuse || fill > 0.62) Rule.CENTER else (aiRule?.takeIf { it != Rule.AUTO } ?: Rule.THIRDS)
    }
    val t = if (rule == Rule.GOLDEN) 0.382 else 1.0 / 3.0
    // 每个目标点：横向位置、纵向位置、扣分（落在线上但不在交点上的略扣一点）
    val targets: Array<DoubleArray> = if (rule == Rule.CENTER) arrayOf(doubleArrayOf(0.5, 0.5, 0.0)) else arrayOf(
        doubleArrayOf(t, t, 0.0), doubleArrayOf(1 - t, t, 0.0), doubleArrayOf(t, 1 - t, 0.0), doubleArrayOf(1 - t, 1 - t, 0.0),
        doubleArrayOf(t, 0.5, 0.1), doubleArrayOf(1 - t, 0.5, 0.1), doubleArrayOf(0.5, t, 0.1), doubleArrayOf(0.5, 1 - t, 0.1),
    )
    val target = lerp(0.3, 0.8, tight)
    val sMin = lerp(0.86, 0.42, tight)

    fun sum(x: Double, y: Double, cw: Double, ch: Double): Double {
        val x0 = (x * w).roundToInt(); val y0 = (y * h).roundToInt()
        val x1 = min(w, ((x + cw) * w).roundToInt()); val y1 = min(h, ((y + ch) * h).roundToInt())
        return an.integ[y1 * w1 + x1] - an.integ[y0 * w1 + x1] - an.integ[y1 * w1 + x0] + an.integ[y0 * w1 + x0]
    }

    var bestScore = -1e9
    var bx = 0.0; var by = 0.0; var bw = mW; var bh = mH; var bu = 0.5; var bv = 0.5
    var s = 1.0
    while (s >= sMin - 1e-9) {
        val cw = mW * s; val ch = mH * s
        val nx = max(1, ceil((1 - cw) * 70).toInt()); val ny = max(1, ceil((1 - ch) * 70).toInt())
        for (iy in 0..ny) {
            val y = (1 - ch) * iy / ny
            for (ix in 0..nx) {
                val x = (1 - cw) * ix / nx
                val inside = sum(x, y, cw, ch) / an.total
                val ox = max(0.0, min(x + cw, bx1) - max(x, bx0)); val oy = max(0.0, min(y + ch, by1) - max(y, by0))
                val contain = (ox * oy) / (bwN * bhN)
                val u = (cxN - x) / cw; val v = (cyN - y) / ch
                var comp = 0.0
                for (p in targets) {
                    val c = exp(-((u - p[0]) * (u - p[0]) + (v - p[1]) * (v - p[1])) / 0.0242) - p[2]
                    if (c > comp) comp = c
                }
                val fill = max(bwN / cw, bhN / ch)
                val sizeT = if (an.diffuse) s else 1 - min(1.0, abs(fill - target) / target)
                val m = min(min((bx0 - x) / cw, (x + cw - bx1) / cw), min((by0 - y) / ch, (y + ch - by1) / ch))
                val score = 2.2 * inside + 2.5 * contain + 1.3 * comp + 1.0 * sizeT + 0.5 * clampD(m / 0.05, -1.0, 1.0) + 0.4 * s
                if (score > bestScore) { bestScore = score; bx = x; by = y; bw = cw; bh = ch; bu = u; bv = v }
            }
        }
        s -= 0.04
    }
    // 浮点误差可能让框超出 1 一点点，收回来
    val fw = min(bw, 1.0); val fh = min(bh, 1.0)
    return Crop(clampD(bx, 0.0, 1 - fw), clampD(by, 0.0, 1 - fh), fw, fh, true, rule, describe(rule, bu, bv, an.diffuse))
}
