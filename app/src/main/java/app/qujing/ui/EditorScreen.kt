package app.qujing.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qujing.data.PhotoItem
import app.qujing.data.PhotoViewModel
import app.qujing.data.RATIOS
import app.qujing.data.RatioDef
import app.qujing.data.Status
import app.qujing.engine.Crop
import app.qujing.engine.Rule
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun EditorScreen(vm: PhotoViewModel, onAdd: () -> Unit) {
    val item = vm.current
    var showExport by remember { mutableStateOf(false) }
    val ratio = RATIOS.firstOrNull { it.key == vm.ratioKey } ?: RATIOS[2]

    // 当前这张、当前比例下的裁剪框：手动拖过的优先，否则按构图方式和松紧现算
    val auto: Crop? = if (item != null && item.status == Status.READY) {
        remember(item.id, item.analysisVersion, ratio.key, vm.rule, vm.tight) { vm.autoCrop(item, ratio) }
    } else {
        null
    }
    val crop: Crop? = if (item != null) item.manual[ratio.key] ?: auto else null

    Column(Modifier.fillMaxSize().background(QColors.bg).systemBarsPadding()) {
        TopBar(vm, item, onExport = { showExport = true })

        Box(Modifier.weight(1f).fillMaxWidth().background(QColors.stage), contentAlignment = Alignment.Center) {
            val work = vm.work
            when {
                item == null -> Unit
                item.status == Status.ERROR -> Hint("这张照片读不出来。换一张 JPG、PNG 或 WebP 试试。")
                item.status == Status.PENDING || work == null || crop == null -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Hint("正在分析照片…")
                    }
                }
                else -> Stage(vm, item, work, crop) { item.manual[ratio.key] = it }
            }
            val msg = vm.message
            if (msg != null) {
                LaunchedEffect(msg) {
                    delay(3500)
                    if (vm.message == msg) vm.message = null
                }
                Text(
                    msg, color = QColors.bg, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                        .background(QColors.ink, RoundedCornerShape(6.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        if (item != null && item.status == Status.READY && crop != null) Controls(vm, item, ratio, crop)
        Filmstrip(vm, onAdd)
    }

    if (showExport) ExportDialog(vm) { showExport = false }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = QColors.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 24.dp))
}

@Composable
private fun TopBar(vm: PhotoViewModel, item: PhotoItem?, onExport: () -> Unit) {
    val ready = vm.photos.count { it.status == Status.READY }
    val total = ready * vm.exportKeys.size
    Row(
        Modifier.fillMaxWidth().background(QColors.panel).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("取景", color = QColors.ink, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Serif)
        if (item != null) {
            Text(
                "${vm.photos.indexOf(item) + 1} / ${vm.photos.size}",
                color = QColors.muted, fontSize = 14.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        if (item != null) TextButton(onClick = { vm.remove(item) }) { Text("移除") }
        Button(onClick = onExport, enabled = vm.busy == null && ready > 0) {
            Text(vm.busy ?: if (total > 0) "导出 $total 张" else "导出", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Stage(vm: PhotoViewModel, item: PhotoItem, work: Bitmap, crop: Crop, onChange: (Crop) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        val k = min(maxWidth.value / work.width, maxHeight.value / work.height)
        Box(Modifier.size((work.width * k).dp, (work.height * k).dp)) {
            Image(
                bitmap = remember(work) { work.asImageBitmap() },
                contentDescription = item.name,
                contentScale = ContentScale.FillBounds,
                // 拖角度滑杆时先把画面跟着转，松手后再换成重新拉直的图
                modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = item.deg - vm.workDeg },
            )
            CropOverlay(crop, Modifier.fillMaxSize(), onChange)
        }
    }
}

@Composable
private fun Controls(vm: PhotoViewModel, item: PhotoItem, ratio: RatioDef, crop: Crop) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 说明：用了哪种构图、输出多大
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (crop.auto) "${crop.rule.label} · ${crop.text}" else "手动调整",
                color = QColors.ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!crop.auto) {
                TextButton(onClick = { item.manual.remove(ratio.key) }) { Text("恢复 AI 构图") }
            }
            var ow = crop.w * item.workW * item.fullScale
            var oh = crop.h * item.workH * item.fullScale
            val long = max(ow, oh)
            if (vm.outSide > 0 && long > vm.outSide) { ow *= vm.outSide / long; oh *= vm.outSide / long }
            Text(
                "${ow.roundToInt()} × ${oh.roundToInt()}",
                color = QColors.muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        // 输出比例
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(RATIOS, key = { it.key }) { r ->
                RatioChip(r, on = r.key == ratio.key, origAspect = item.workW.toFloat() / item.workH) { vm.ratioKey = r.key }
            }
        }

        // 构图方式
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, QColors.line, RoundedCornerShape(8.dp)),
        ) {
            for (r in Rule.entries) {
                val on = vm.rule == r
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp).background(if (on) QColors.ink else Color.Transparent).clickable { vm.rule = r },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(r.label, color = if (on) QColors.bg else QColors.ink, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }

        // 松紧
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("宽松", color = QColors.muted, fontSize = 12.sp, modifier = Modifier.width(44.dp))
            Slider(value = vm.tight, onValueChange = { vm.tight = it }, modifier = Modifier.weight(1f))
            Text("紧凑", color = QColors.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp))
        }

        // 拉直
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("拉直", color = QColors.muted, fontSize = 12.sp, modifier = Modifier.width(44.dp))
            Slider(
                value = item.deg,
                onValueChange = { item.deg = it },
                onValueChangeFinished = { vm.applyDeg(item, item.deg) },
                valueRange = -15f..15f,
                modifier = Modifier.weight(1f),
            )
            val d = item.deg
            val sign = if (d > 0.05f) "+" else if (d < -0.05f) "−" else ""
            Text(
                "$sign${"%.1f".format(abs(d))}°",
                color = QColors.ink, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 10.dp).width(52.dp),
            )
            TextButton(onClick = { vm.applyDeg(item, (-item.tiltAngle).toFloat()) }) { Text("自动") }
        }
    }
}

@Composable
private fun RatioChip(r: RatioDef, on: Boolean, origAspect: Float, onClick: () -> Unit) {
    val ink = if (on) QColors.accent else QColors.ink
    val a = (r.aspect?.toFloat() ?: origAspect).coerceIn(0.4f, 2.5f)
    val iw = if (a >= 1f) 26f else 26f * a
    val ih = if (a >= 1f) 26f / a else 26f
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.width(56.dp).height(72.dp).clip(shape)
            .border(1.5.dp, if (on) QColors.accent else QColors.line, shape)
            .background(if (on) QColors.accent.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Box(Modifier.size(iw.dp, ih.dp).border(1.5.dp, ink, RoundedCornerShape(2.dp)))
        }
        Text(r.name, color = ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Filmstrip(vm: PhotoViewModel, onAdd: () -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().background(QColors.panel),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(vm.photos, key = { it.id }) { p ->
            val on = p.id == vm.currentId
            val thumb = p.thumb
            val frame = Modifier.height(56.dp)
                .border(if (on) 3.dp else 1.dp, if (on) QColors.accent else QColors.line)
                .clickable { vm.select(p.id) }
            if (thumb != null) {
                Image(
                    bitmap = remember(thumb) { thumb.asImageBitmap() },
                    contentDescription = p.name,
                    contentScale = ContentScale.Crop,
                    modifier = frame.aspectRatio(thumb.width.toFloat() / thumb.height),
                )
            } else {
                Box(frame.width(56.dp).background(QColors.line), contentAlignment = Alignment.Center) {
                    Text(if (p.status == Status.ERROR) "!" else "…", color = QColors.muted)
                }
            }
        }
        item(key = "add") {
            Box(
                Modifier.size(56.dp).border(1.5.dp, QColors.muted, RoundedCornerShape(4.dp)).clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", color = QColors.muted, fontSize = 24.sp)
            }
        }
    }
}
