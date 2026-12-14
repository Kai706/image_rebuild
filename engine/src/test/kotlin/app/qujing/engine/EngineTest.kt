package app.qujing.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.LinearGradientPaint
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 用画出来的三张场景验证引擎。场景和网页原型里的示例图是同一套：
 * 歪了 3.4° 的海边帆船、街角的红衣行人、桌上的橙子（旁边有一块斜放的桌布）。
 */
class EngineTest {

    private fun canvas(w: Int, h: Int): Pair<BufferedImage, Graphics2D> {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        return img to g
    }

    private fun poly(vararg pts: Double) = Path2D.Double().apply {
        moveTo(pts[0], pts[1]); var i = 2
        while (i < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
        closePath()
    }

    private fun grain(img: BufferedImage, seed: Long, amp: Int) {
        val r = Random(seed)
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val c = img.getRGB(x, y); val d = r.nextInt(2 * amp + 1) - amp
            fun ch(v: Int) = (v + d).coerceIn(0, 255)
            img.setRGB(x, y, (0xFF shl 24) or (ch((c shr 16) and 0xFF) shl 16) or (ch((c shr 8) and 0xFF) shl 8) or ch(c and 0xFF))
        }
    }

    private fun pixels(img: BufferedImage) = Pixels(img.width, img.height, img.getRGB(0, 0, img.width, img.height, null, 0, img.width))

    /** 和 App 里一样：绕中心旋转 deg 度，再取内接矩形。 */
    private fun straighten(src: BufferedImage, deg: Double): BufferedImage {
        val ins = inscribed(src.width.toDouble(), src.height.toDouble(), deg)
        val (out, g) = canvas(ins.w.roundToInt(), ins.h.roundToInt())
        g.translate(ins.w / 2, ins.h / 2); g.rotate(Math.toRadians(deg)); g.drawImage(src, -src.width / 2, -src.height / 2, null)
        g.dispose()
        return out
    }

    private fun sea(tiltDeg: Double): BufferedImage {
        val w = 1800; val h = 1200; val hy = 640f
        val (img, g) = canvas(w, h)
        val r = Random(7)
        g.translate(w / 2.0, h / 2.0); g.rotate(Math.toRadians(tiltDeg)); g.translate(-w / 2.0, -h / 2.0)
        g.paint = LinearGradientPaint(0f, -300f, 0f, hy, floatArrayOf(0f, 0.55f, 0.86f, 1f), arrayOf(Color(0x33507f), Color(0x8aa0bd), Color(0xe9c3a0), Color(0xf3d9b4)))
        g.fillRect(-400, -400, w + 800, hy.toInt() + 400)
        g.color = Color(0x5b6f8c)
        g.fill(poly(-200.0, 640.0, 60.0, 606.0, 240.0, 582.0, 430.0, 610.0, 640.0, 628.0, 760.0, 640.0))
        g.paint = LinearGradientPaint(0f, hy, 0f, h + 300f, floatArrayOf(0f, 0.35f, 1f), arrayOf(Color(0x3f7f93), Color(0x235a70), Color(0x0f3447)))
        g.fillRect(-400, hy.toInt(), w + 800, h - hy.toInt() + 500)
        repeat(420) {
            val y = hy + 4 + Math.pow(r.nextDouble(), 1.6) * 760; val x = -400 + r.nextDouble() * (w + 800); val l = 20 + r.nextDouble() * 120 * (y - hy) / 400
            g.color = Color(1f, 1f, 1f, (0.04 + r.nextDouble() * 0.1).toFloat()); g.stroke = BasicStroke((1 + (y - hy) / 260).toFloat())
            g.draw(Line2D.Double(x, y, x + l, y))
        }
        val bx = 500.0; val by = 850.0
        g.color = Color(0xf7f2e6); g.fill(poly(bx + 4, by - 224, bx + 4, by - 16, bx + 108, by - 16))
        g.color = Color(0xe6dcc8); g.fill(poly(bx - 6, by - 180, bx - 6, by - 16, bx - 76, by - 16))
        g.color = Color(0xc5301c); g.fill(poly(bx + 4, by - 244, bx + 36, by - 234, bx + 4, by - 224))
        g.color = Color(0x1b222c); g.stroke = BasicStroke(5f); g.draw(Line2D.Double(bx, by - 246, bx, by))
        g.fill(poly(bx - 96, by - 8, bx + 124, by - 8, bx + 92, by + 20, bx - 72, by + 20))
        g.dispose(); grain(img, 1, 6)
        return img
    }

    private fun street(): BufferedImage {
        val w = 1200; val h = 1600
        val (img, g) = canvas(w, h)
        g.color = Color(0xd8d2c6); g.fillRect(0, 0, w, h)
        g.color = Color(0xaab0aa); g.fillRect(0, 1010, w, 330)
        g.color = Color(0x8e948f); g.fillRect(0, 1004, w, 10)
        g.color = Color(0xbfc3ba); g.fillRect(110, 470, 300, 870)
        g.color = Color(0x8b9088); g.stroke = BasicStroke(8f); g.drawRect(110, 470, 300, 870)
        g.color = Color(0x6b6966); g.fillRect(0, 1340, w, 260)
        val px = 840; val py = 1380
        g.color = Color(0x20263a); g.fillRect(px - 44, py - 290, 36, 286); g.fillRect(px + 8, py - 290, 36, 286)
        g.color = Color(0xc5301c); g.fill(poly(px - 74.0, py - 610.0, px + 74.0, py - 610.0, px + 92.0, py - 250.0, px - 92.0, py - 250.0))
        g.color = Color(0xa82814); g.fillRect(px - 110, py - 590, 34, 250); g.fillRect(px + 76, py - 590, 34, 250)
        g.color = Color(0xe3b190); g.fill(Ellipse2D.Double(px - 50.0, py - 766.0, 100.0, 120.0))
        g.color = Color(0x231c1a); g.fillRect(px - 56, py - 776, 112, 40)
        g.dispose(); grain(img, 2, 7)
        return img
    }

    private fun table(): BufferedImage {
        val w = 1600; val h = 1200
        val (img, g) = canvas(w, h)
        g.color = Color(0x4b5a63); g.fillRect(0, 0, w, h)
        g.color = Color(0, 0, 0, 70); for (i in 0..5) g.fillRect(0, i * 200, w, 3)
        // 斜放的条纹桌布：局部斜线，不应该被当成「画面歪了」
        val t = g.transform
        g.translate(330.0, 880.0); g.rotate(-0.16)
        g.color = Color(0xe8e3d6); g.fillRect(-250, -190, 500, 380)
        g.color = Color(120, 130, 140, 128); g.stroke = BasicStroke(3f)
        var i = -210; while (i < 250) { g.drawLine(i, -190, i, 190); i += 44 }
        g.transform = t
        val cx = 1060.0; val cy = 520.0
        g.color = Color(0xf4f1ea); g.fill(Ellipse2D.Double(cx - 250, cy - 250, 500.0, 500.0))
        g.color = Color(0x3f6fa8); g.stroke = BasicStroke(9f); g.draw(Ellipse2D.Double(cx - 226, cy - 226, 452.0, 452.0))
        g.color = Color(0xf28a1b); g.fill(Ellipse2D.Double(cx - 154, cy - 126, 184.0, 184.0)); g.fill(Ellipse2D.Double(cx, cy - 40, 168.0, 168.0))
        g.dispose(); grain(img, 3, 6)
        return img
    }

    @Test fun `tilted horizon is measured and a level scene is left alone`() {
        val t = estimateTilt(pixels(sea(3.4)))
        println("sea tilt = ${t.angle} conf=${t.confidence} span=${t.span}")
        assertEquals(3.4, t.angle, 0.25)
        assertEquals(0.0, estimateTilt(pixels(street())).angle, 1e-9)
    }

    @Test fun `a slanted tablecloth does not rotate the picture`() {
        val t = estimateTilt(pixels(table()))
        println("table tilt = ${t.angle} conf=${t.confidence} span=${t.span}")
        assertEquals(0.0, t.angle, 1e-9)
    }

    @Test fun `the sailboat is the subject and stays whole in every ratio`() {
        val src = sea(3.4)
        val work = straighten(src, -estimateTilt(pixels(src)).angle)
        val an = analyze(pixels(work))
        val b = an.bbox
        println("sea bbox = ${b.x0 / an.w}..${b.x1 / an.w} x ${b.y0 / an.h}..${b.y1 / an.h} diffuse=${an.diffuse}")
        assertTrue("主体框应该落在帆船上", b.x0 / an.w > 0.12 && b.x1 / an.w < 0.42 && b.width / an.w < 0.3)
        // 帆船在拉直后的图里大约在横向 0.22–0.35
        for (ratio in listOf(1.0, 4.0 / 5, 3.0 / 4, 9.0 / 16, 16.0 / 9, null)) {
            val c = bestCrop(an, ratio)
            println("sea ratio=$ratio -> $c")
            assertTrue("比例 $ratio 切到了帆船", c.x <= 0.23 && c.x + c.w >= 0.34)
            val got = (c.w * an.pw) / (c.h * an.ph)
            assertEquals(ratio ?: (an.pw.toDouble() / an.ph), got, 0.01)
            assertTrue(c.x >= -1e-9 && c.y >= -1e-9 && c.x + c.w <= 1 + 1e-9 && c.y + c.h <= 1 + 1e-9)
        }
        assertEquals(Rule.THIRDS, bestCrop(an, 4.0 / 5).rule)
    }

    @Test fun `the person is the subject of the street scene`() {
        val an = analyze(pixels(street()))
        val mid = (an.bbox.x0 + an.bbox.x1) / 2 / an.w
        println("street bbox mid x = $mid, cx=${an.cx / an.w}")
        assertTrue(abs(mid - 0.70) < 0.08)
        val c = bestCrop(an, 9.0 / 16)
        println("street 9:16 -> $c")
        assertTrue("9:16 切到了行人", c.x <= 0.61 && c.x + c.w >= 0.80)
    }

    @Test fun `the plate is the subject and manual rules are honoured`() {
        val an = analyze(pixels(table()))
        val mid = (an.bbox.x0 + an.bbox.x1) / 2 / an.w
        println("table bbox mid x = $mid")
        assertTrue(abs(mid - 0.66) < 0.1)
        val centre = bestCrop(an, 1.0, Rule.CENTER)
        assertEquals(Rule.CENTER, centre.rule)
        val u = (an.cx / an.w - centre.x) / centre.w
        assertTrue("居中构图时主体应该靠近中线，实际 u=$u", abs(u - 0.5) < 0.12)
    }

    @Test fun `an outside subject box overrides the built-in detector`() {
        val an = analyze(pixels(street()), Box(0.08, 0.3, 0.36, 0.85))   // 假设 Claude 说主体是那扇门
        val c = bestCrop(an, 9.0 / 16)
        println("street with ai box -> $c")
        assertTrue(c.x <= 0.09 && c.x + c.w >= 0.35)
    }

    @Test fun `images are pre-sized the way Claude resizes them`() {
        // 这几组数字来自 Claude 文档里的示例
        assertEquals(924 to 1307, claudeImageSize(1075, 1520))
        assertEquals(1456 to 819, claudeImageSize(1920, 1080))
        assertEquals(1269 to 952, claudeImageSize(2000, 1500))
        assertEquals(1000 to 1000, claudeImageSize(1000, 1000))
        assertEquals(1456 to 819, claudeImageSize(3840, 2160))
    }

    @Test fun `pixel boxes from Claude become checked proportions`() {
        val p = proposalFromPixels(100.0, 50.0, 700.0, 800.0, 1000, 1000, "  竖构图 ", "理由")!!
        assertEquals(0.1, p.x, 1e-9); assertEquals(0.05, p.y, 1e-9); assertEquals(0.6, p.w, 1e-9); assertEquals(0.75, p.h, 1e-9)
        assertEquals("竖构图", p.title)
        // 坐标给反了、超出画面都能纠正；太小的框丢掉
        val q = proposalFromPixels(1200.0, 900.0, -50.0, 100.0, 1000, 1000, "", "")!!
        assertEquals(0.0, q.x, 1e-9); assertEquals(1.0, q.w, 1e-9); assertEquals("方案", q.title)
        assertEquals(null, proposalFromPixels(10.0, 10.0, 60.0, 900.0, 1000, 1000, "细条", ""))
        assertEquals(null, proposalFromPixels(Double.NaN, 0.0, 500.0, 500.0, 1000, 1000, "坏的", ""))
        val a = Proposal(0.1, 0.1, 0.5, 0.5, "a", ""); val b = Proposal(0.11, 0.1, 0.5, 0.5, "b", ""); val c = Proposal(0.4, 0.4, 0.5, 0.5, "c", "")
        assertEquals(listOf("a", "c"), distinctProposals(listOf(a, b, c)).map { it.title })
    }

    @Test fun `local fallback offers different crops that keep the subject`() {
        val src = sea(3.4)
        val an = analyze(pixels(straighten(src, -estimateTilt(pixels(src)).angle)))
        val list = localProposals(an)
        println("local proposals: " + list.joinToString { "${it.title} ${"%.2f".format(it.x)},${"%.2f".format(it.y)} ${"%.2f".format(it.w)}x${"%.2f".format(it.h)}" })
        assertTrue(list.size >= 2)
        for (p in list) assertTrue("${p.title} 切到了帆船", p.x <= 0.23 && p.x + p.w >= 0.34)
    }

    @Test fun `version tags compare by their numbers`() {
        assertTrue(isNewerVersion("v0.2.0", "0.1.9"))
        assertTrue(isNewerVersion("v1.0", "0.9.9"))
        assertTrue(isNewerVersion("0.1.1", "0.1"))
        assertTrue(!isNewerVersion("v0.2.0", "0.2.0"))
        assertTrue(!isNewerVersion("v0.1.0", "0.2.0"))
    }
}
