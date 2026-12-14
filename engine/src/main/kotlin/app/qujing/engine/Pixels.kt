package app.qujing.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 一张图的像素，ARGB 排列，和 Android 的 Bitmap.getPixels 输出一致。 */
class Pixels(val w: Int, val h: Int, val argb: IntArray) {
    init {
        require(w > 0 && h > 0 && argb.size == w * h) { "像素数量和宽高对不上" }
    }

    /** 等比缩小到最长边不超过 [maxSide]（面积平均，不放大）。 */
    fun scaledToFit(maxSide: Int): Pixels {
        val k = min(1.0, maxSide.toDouble() / max(w, h))
        val dw = max(min(8, w), (w * k).roundToInt())
        val dh = max(min(8, h), (h * k).roundToInt())
        if (dw == w && dh == h) return this
        val out = IntArray(dw * dh)
        for (dy in 0 until dh) {
            val y0 = dy * h / dh
            val y1 = max(y0 + 1, (dy + 1) * h / dh)
            for (dx in 0 until dw) {
                val x0 = dx * w / dw
                val x1 = max(x0 + 1, (dx + 1) * w / dw)
                var r = 0L; var g = 0L; var b = 0L
                for (y in y0 until y1) {
                    val row = y * w
                    for (x in x0 until x1) {
                        val c = argb[row + x]
                        r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
                    }
                }
                val n = ((y1 - y0) * (x1 - x0)).toLong()
                out[dy * dw + dx] = (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
            }
        }
        return Pixels(dw, dh, out)
    }
}

data class SizeD(val w: Double, val h: Double)

/** 把 W×H 的图旋转 [deg] 度后，能放进去的、与原图同比例的最大正放矩形。 */
fun inscribed(w: Double, h: Double, deg: Double): SizeD {
    val a = Math.toRadians(abs(deg))
    val r = max(w / h, h / w)
    val s = 1.0 / (cos(a) + r * sin(a))
    return SizeD(w * s, h * s)
}

internal fun clampI(v: Int, lo: Int, hi: Int): Int = if (v < lo) lo else if (v > hi) hi else v
internal fun clampD(v: Double, lo: Double, hi: Double): Double = if (v < lo) lo else if (v > hi) hi else v

/** 半径为 r 的方框模糊（横竖各一遍）。 */
internal fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
    val t = FloatArray(a.size)
    val o = FloatArray(a.size)
    val n = (2 * r + 1).toFloat()
    for (y in 0 until h) {
        val row = y * w
        var s = 0f
        for (x in -r..r) s += a[row + clampI(x, 0, w - 1)]
        for (x in 0 until w) {
            t[row + x] = s / n
            s += a[row + clampI(x + r + 1, 0, w - 1)] - a[row + clampI(x - r, 0, w - 1)]
        }
    }
    for (x in 0 until w) {
        var s = 0f
        for (y in -r..r) s += t[clampI(y, 0, h - 1) * w + x]
        for (y in 0 until h) {
            o[y * w + x] = s / n
            s += t[clampI(y + r + 1, 0, h - 1) * w + x] - t[clampI(y - r, 0, h - 1) * w + x]
        }
    }
    return o
}
