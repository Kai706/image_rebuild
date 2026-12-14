package app.qujing.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.qujing.engine.Crop
import kotlin.math.abs
import kotlin.math.min

/**
 * 盖在照片上的裁剪框：框外压暗，框内画三分线，四角是红色的取景角。
 * 拖框内移动，拖四角缩放（比例锁定）。坐标都是占照片宽高的比例。
 */
@Composable
fun CropOverlay(crop: Crop, modifier: Modifier = Modifier, onChange: (Crop) -> Unit) {
    val current by rememberUpdatedState(crop)
    val report by rememberUpdatedState(onChange)
    Canvas(
        modifier.pointerInput(Unit) {
            val grab = 40.dp.toPx()
            var corner = 0   // 0 = 移动整个框；1 左上，2 右上，3 左下，4 右下
            detectDragGestures(
                onDragStart = { pos ->
                    val c = current
                    val l = (c.x * size.width).toFloat()
                    val t = (c.y * size.height).toFloat()
                    val r = ((c.x + c.w) * size.width).toFloat()
                    val b = ((c.y + c.h) * size.height).toFloat()
                    fun near(x: Float, y: Float) = abs(pos.x - x) < grab && abs(pos.y - y) < grab
                    corner = when {
                        near(l, t) -> 1
                        near(r, t) -> 2
                        near(l, b) -> 3
                        near(r, b) -> 4
                        else -> 0
                    }
                },
                onDrag = { change, drag ->
                    change.consume()
                    val c = current
                    val dx = drag.x / size.width.toDouble()
                    val dy = drag.y / size.height.toDouble()
                    if (corner == 0) {
                        report(c.copy(x = (c.x + dx).coerceIn(0.0, 1 - c.w), y = (c.y + dy).coerceIn(0.0, 1 - c.h), auto = false))
                    } else {
                        val ratio = c.w / c.h
                        val west = corner == 1 || corner == 3
                        val north = corner == 1 || corner == 2
                        val ax = if (west) c.x + c.w else c.x      // 对角的那个点固定不动
                        val ay = if (north) c.y + c.h else c.y
                        val maxW = min(if (west) ax else 1 - ax, (if (north) ay else 1 - ay) * ratio)
                        if (maxW > 0.0) {
                            val grow = ((if (west) -dx else dx) + (if (north) -dy else dy) * ratio) / 2
                            val nw = (c.w + grow).coerceIn(min(0.15, maxW), maxW)
                            val nh = nw / ratio
                            report(c.copy(x = if (west) ax - nw else ax, y = if (north) ay - nh else ay, w = nw, h = nh, auto = false))
                        }
                    }
                },
            )
        },
    ) {
        val l = (crop.x * size.width).toFloat()
        val t = (crop.y * size.height).toFloat()
        val r = ((crop.x + crop.w) * size.width).toFloat()
        val b = ((crop.y + crop.h) * size.height).toFloat()
        val dim = Color(0xA8080809)
        drawRect(dim, Offset.Zero, Size(size.width, t))
        drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(dim, Offset(0f, t), Size(l, b - t))
        drawRect(dim, Offset(r, t), Size(size.width - r, b - t))

        val thin = 1.dp.toPx()
        val grid = Color.White.copy(alpha = 0.5f)
        for (k in 1..2) {
            val x = l + (r - l) * k / 3
            val y = t + (b - t) * k / 3
            drawLine(grid, Offset(x, t), Offset(x, b), thin)
            drawLine(grid, Offset(l, y), Offset(r, y), thin)
        }
        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(1.5.dp.toPx()))

        val arm = 18.dp.toPx()
        val thick = 3.dp.toPx()
        fun bracket(x: Float, y: Float, sx: Float, sy: Float) {
            drawLine(QColors.accent, Offset(x, y), Offset(x + sx * arm, y), thick)
            drawLine(QColors.accent, Offset(x, y), Offset(x, y + sy * arm), thick)
        }
        bracket(l, t, 1f, 1f)
        bracket(r, t, -1f, 1f)
        bracket(l, b, 1f, -1f)
        bracket(r, b, -1f, -1f)
    }
}
