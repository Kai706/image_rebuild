package app.qujing.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.qujing.engine.Proposal

/**
 * 盖在整张照片上，标出一个方案会留下哪一块：框外压暗，四角是红色的取景角。
 * 只用来看，不能拖：怎么裁由 AI 决定，用户只在几个方案里选。
 * [proposal] 为 null 表示这张不导出，整张压暗。
 */
@Composable
fun CropFrame(proposal: Proposal?, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val dim = Color(0xB3080809)
        if (proposal == null) {
            drawRect(dim, Offset.Zero, size)
            return@Canvas
        }
        val l = (proposal.x * size.width).toFloat()
        val t = (proposal.y * size.height).toFloat()
        val r = ((proposal.x + proposal.w) * size.width).toFloat()
        val b = ((proposal.y + proposal.h) * size.height).toFloat()
        drawRect(dim, Offset.Zero, Size(size.width, t))
        drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(dim, Offset(0f, t), Size(l, b - t))
        drawRect(dim, Offset(r, t), Size(size.width - r, b - t))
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
