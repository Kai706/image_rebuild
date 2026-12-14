package app.qujing.engine

import kotlin.math.max
import kotlin.math.min

/**
 * 一个裁剪方案。x、y、w、h 是占「拉直后的图」宽高的比例（0..1），长宽比不限。
 * [title] 和 [reason] 是给人看的说明，来自 Claude 或本地算法。
 */
data class Proposal(val x: Double, val y: Double, val w: Double, val h: Double, val title: String, val reason: String)

/**
 * Claude 收到图片后会先把它缩到一定大小再看，返回的坐标是缩小后那张图的像素坐标。
 * 所以发送前先自己缩到这个尺寸，Claude 就不会再缩，坐标可以直接用。
 *
 * 规则来自 Claude 文档「How Claude resizes and pads images」：
 * 每边按 28 像素取整后不超过 [maxEdge]，且 ceil(w/28) × ceil(h/28) 不超过 [maxTokens]。
 * 默认值是标准档的限制；新模型的高分辨率档更宽松，按标准档缩小在两档下都不会被再次缩放。
 */
fun claudeImageSize(width: Int, height: Int, maxEdge: Int = 1568, maxTokens: Int = 1568): Pair<Int, Int> {
    fun cells(a: Int) = (a + 27) / 28
    fun fits(w: Int, h: Int) = cells(w) * 28 <= maxEdge && cells(h) * 28 <= maxEdge && cells(w) * cells(h) <= maxTokens
    if (fits(width, height)) return width to height
    if (height > width) {
        val (h2, w2) = claudeImageSize(height, width, maxEdge, maxTokens)
        return w2 to h2
    }
    val aspect = width.toDouble() / height
    var lo = 1          // 一定放得下
    var hi = width      // 一定放不下
    while (lo + 1 < hi) {
        val mid = (lo + hi) / 2
        if (fits(mid, max(Math.round(mid / aspect).toInt(), 1))) lo = mid else hi = mid
    }
    return lo to max(Math.round(lo / aspect).toInt(), 1)
}

/**
 * 把 Claude 给的像素坐标框（左上 x1,y1、右下 x2,y2）换成比例，并做基本检查。
 * 框太小（任一边不到原图的 12%）或坐标不成立时返回 null。
 */
fun proposalFromPixels(x1: Double, y1: Double, x2: Double, y2: Double, imageW: Int, imageH: Int, title: String, reason: String): Proposal? {
    if (listOf(x1, y1, x2, y2).any { it.isNaN() || it.isInfinite() }) return null
    val l = clampD(min(x1, x2), 0.0, imageW.toDouble()) / imageW
    val r = clampD(max(x1, x2), 0.0, imageW.toDouble()) / imageW
    val t = clampD(min(y1, y2), 0.0, imageH.toDouble()) / imageH
    val b = clampD(max(y1, y2), 0.0, imageH.toDouble()) / imageH
    if (r - l < 0.12 || b - t < 0.12) return null
    return Proposal(l, t, r - l, b - t, title.trim().take(16).ifEmpty { "方案" }, reason.trim().take(80))
}

private fun overlap(a: Proposal, b: Proposal): Double {
    val ix = max(0.0, min(a.x + a.w, b.x + b.w) - max(a.x, b.x))
    val iy = max(0.0, min(a.y + a.h, b.y + b.h) - max(a.y, b.y))
    val inter = ix * iy
    return inter / (a.w * a.h + b.w * b.h - inter)
}

/** 去掉和前面几乎一样的方案，最多留 [limit] 个。 */
fun distinctProposals(list: List<Proposal>, limit: Int = 3): List<Proposal> {
    val out = ArrayList<Proposal>()
    for (p in list) {
        if (out.size >= limit) break
        if (out.none { overlap(it, p) > 0.88 }) out.add(p)
    }
    return out
}

/** 没有网络或没有 API 密钥时的替补：用本地算法出三个方案。 */
fun localProposals(an: Analysis): List<Proposal> {
    val landscape = an.pw >= an.ph
    fun make(aspect: Double?, tight: Double, title: String): Proposal {
        val c = bestCrop(an, aspect, Rule.AUTO, tight)
        return Proposal(c.x, c.y, c.w, c.h, title, "本地算法：${c.rule.label}，${c.text}")
    }
    return distinctProposals(
        listOf(
            make(null, 0.25, "保留原比例"),
            if (landscape) make(4.0 / 5, 0.4, "竖构图") else make(1.0, 0.4, "方形"),
            make(if (landscape) 1.0 else 3.0 / 4, 0.8, "紧凑"),
        ),
    )
}

/** 版本号比较：「v0.2.1」比「0.2.0」新。只比数字部分，位数不够的按 0 算。 */
fun isNewerVersion(remote: String, local: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.', '-', '+').map { it.toIntOrNull() ?: 0 }
    val a = parts(remote)
    val b = parts(local)
    for (i in 0 until max(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
