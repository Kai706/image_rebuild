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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qujing.data.PhotoItem
import app.qujing.data.PhotoViewModel
import app.qujing.data.Status
import app.qujing.data.UpdateState
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 主界面：上面是当前照片（标出选中方案会留下哪一块），中间是 AI 给的几个方案，下面是照片列表。
 * 用户只做一件事：每张照片在几个方案里挑一个，或者标成不导出。
 */
@Composable
fun ReviewScreen(vm: PhotoViewModel, onAdd: () -> Unit, onSettings: () -> Unit) {
    val item = vm.current
    Column(Modifier.fillMaxSize().background(QColors.bg).systemBarsPadding()) {
        UpdateBar()
        TopBar(vm, item, onSettings)

        Box(Modifier.weight(1f).fillMaxWidth().background(QColors.stage), contentAlignment = Alignment.Center) {
            if (item != null) Stage(vm, item)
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

        if (item != null && item.status == Status.READY) Choices(vm, item)
        Filmstrip(vm, onAdd)
    }
}

/** 自动更新的提示条。没有消息时不占位置。 */
@Composable
fun UpdateBar() {
    val text = UpdateState.text ?: return
    Text(
        text, color = QColors.onAccent, fontSize = 13.sp, lineHeight = 18.sp,
        modifier = Modifier.fillMaxWidth().background(QColors.accent).clickable { UpdateState.text = null }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun TopBar(vm: PhotoViewModel, item: PhotoItem?, onSettings: () -> Unit) {
    val count = vm.photos.count { it.status == Status.READY && it.chosenProposal != null }
    Row(
        Modifier.fillMaxWidth().background(QColors.panel).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("取景", color = QColors.ink, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Serif)
        if (item != null) {
            Text(
                "${vm.photos.indexOf(item) + 1} / ${vm.photos.size}",
                color = QColors.muted, fontSize = 14.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onSettings) { Text("设置") }
        Button(onClick = { vm.export() }, enabled = vm.busy == null && count > 0) {
            Text(vm.busy ?: if (count > 0) "导出 $count 张" else "导出", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Stage(vm: PhotoViewModel, item: PhotoItem) {
    val work = vm.work
    when (item.status) {
        Status.ERROR -> {
            Column(
                Modifier.padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(item.error ?: "出错了。", color = QColors.ink, fontSize = 15.sp, lineHeight = 22.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { vm.retry(item, local = false) }) { Text("重试") }
                    OutlinedButton(onClick = { vm.retry(item, local = true) }) { Text("改用本地算法") }
                }
                TextButton(onClick = { vm.remove(item) }) { Text("移除这张") }
            }
        }
        Status.READY -> {
            if (work != null) Picture(work, item.name) { CropFrame(item.chosenProposal, Modifier.fillMaxSize()) }
        }
        else -> {
            // 排队或处理中：图已经读出来了就先显示，上面盖一层进度说明
            if (work != null) Picture(work, item.name) { CropFrame(null, Modifier.fillMaxSize()) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator()
                Text(
                    when {
                        item.status == Status.PENDING -> "排队中…"
                        vm.hasKey -> "Claude 正在看这张照片…"
                        else -> "正在分析照片…"
                    },
                    color = QColors.ink, fontSize = 14.sp,
                )
            }
        }
    }
}

/** 把整张照片按比例放进可用空间，[overlay] 画在照片正上方、和照片一样大。 */
@Composable
private fun Picture(work: Bitmap, name: String, overlay: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        val k = min(maxWidth.value / work.width, maxHeight.value / work.height)
        Box(Modifier.size((work.width * k).dp, (work.height * k).dp)) {
            Image(
                bitmap = remember(work) { work.asImageBitmap() },
                contentDescription = name,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            overlay()
        }
    }
}

@Composable
private fun Choices(vm: PhotoViewModel, photo: PhotoItem) {
    val chosen = photo.options.getOrNull(photo.chosen)
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 选中方案的说明
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (chosen != null) {
                val p = chosen.proposal
                val w = (p.w * photo.workW * photo.fullScale).roundToInt()
                val h = (p.h * photo.workH * photo.fullScale).roundToInt()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title, color = QColors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("$w × $h", color = QColors.muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                }
                Text(p.reason, color = QColors.ink, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            } else {
                Text("这张不导出", color = QColors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                when {
                    !photo.byClaude -> "这组方案来自手机上的本地算法，没有用 Claude。"
                    photo.subject.isNotBlank() -> "Claude 的方案 · 它看到的主体：${photo.subject}"
                    else -> "Claude 的方案"
                },
                color = QColors.muted, fontSize = 12.sp,
            )
        }

        // 方案：点一下就选它
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(photo.options) { i, option ->
                val on = photo.chosen == i
                Column(
                    Modifier.clickable { photo.chosen = i },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Image(
                        bitmap = remember(option.preview) { option.preview.asImageBitmap() },
                        contentDescription = option.proposal.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.height(104.dp)
                            .aspectRatio((option.preview.width.toFloat() / option.preview.height).coerceIn(0.45f, 2.4f))
                            .border(if (on) 3.dp else 1.dp, if (on) QColors.accent else QColors.line),
                    )
                    Text(
                        if (i == 0) "推荐 · ${option.proposal.title}" else option.proposal.title,
                        color = if (on) QColors.accent else QColors.muted, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            item(key = "skip") {
                val on = photo.chosen == PhotoItem.SKIP
                Column(
                    Modifier.clickable { photo.chosen = PhotoItem.SKIP },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.size(104.dp).border(if (on) 3.dp else 1.dp, if (on) QColors.accent else QColors.line),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("都不要", color = if (on) QColors.accent else QColors.muted, fontSize = 14.sp)
                    }
                    Text("不导出这张", color = if (on) QColors.accent else QColors.muted, fontSize = 12.sp)
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.regenerate(photo) }) { Text("换一组方案") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.remove(photo) }) { Text("移除这张") }
        }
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
            Box(contentAlignment = Alignment.BottomEnd) {
                if (thumb != null) {
                    Image(
                        bitmap = remember(thumb) { thumb.asImageBitmap() },
                        contentDescription = p.name,
                        contentScale = ContentScale.Crop,
                        modifier = frame.aspectRatio(thumb.width.toFloat() / thumb.height),
                    )
                } else {
                    Box(frame.width(56.dp).background(QColors.line))
                }
                // 右下角的小字：这张的状态
                val tag = when {
                    p.status == Status.ERROR -> "出错"
                    p.status != Status.READY -> "…"
                    p.chosen == PhotoItem.SKIP -> "不导出"
                    else -> null
                }
                if (tag != null) {
                    Text(
                        tag, color = QColors.ink, fontSize = 10.sp,
                        modifier = Modifier.background(QColors.stage.copy(alpha = 0.8f)).padding(horizontal = 4.dp, vertical = 1.dp),
                    )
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
