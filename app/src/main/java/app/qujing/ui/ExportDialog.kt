package app.qujing.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qujing.data.Imaging
import app.qujing.data.PhotoViewModel
import app.qujing.data.RATIOS
import app.qujing.data.Status

private val SIZES = listOf(0 to "保持原图分辨率", 2048 to "长边 2048 px", 1080 to "长边 1080 px")

/** 导出前的确认：导出哪些比例、多大。每张照片 × 每个勾选的比例 = 一个文件。 */
@Composable
fun ExportDialog(vm: PhotoViewModel, onClose: () -> Unit) {
    val ready = vm.photos.count { it.status == Status.READY }
    val total = ready * vm.exportKeys.size
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("导出") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "$ready 张照片 × ${vm.exportKeys.size} 个比例 = $total 张",
                    fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = QColors.accent,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Text("输出比例", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = QColors.muted)
                for (r in RATIOS) {
                    val on = r.key in vm.exportKeys
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { if (on) vm.exportKeys.remove(r.key) else vm.exportKeys.add(r.key) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(checked = on, onCheckedChange = null)
                        Column {
                            Text(r.name, fontFamily = FontFamily.Monospace, fontSize = 15.sp)
                            Text(r.hint, fontSize = 12.sp, color = QColors.muted)
                        }
                    }
                }
                Text("尺寸", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = QColors.muted, modifier = Modifier.padding(top = 10.dp))
                for ((side, label) in SIZES) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { vm.outSide = side },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(selected = vm.outSide == side, onClick = null)
                        Text(label, fontSize = 15.sp)
                    }
                }
                Text(
                    "存到相册「${Imaging.ALBUM}」，原图不会被改动。",
                    fontSize = 12.sp, color = QColors.muted, modifier = Modifier.padding(top = 10.dp),
                )
            }
        },
        confirmButton = {
            Button(onClick = { vm.export(); onClose() }, enabled = total > 0) { Text("保存到相册") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("取消") }
        },
    )
}
