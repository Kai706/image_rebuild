package app.qujing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomeScreen(onPick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(QColors.bg).systemBarsPadding().padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        Text("取景", color = QColors.ink, fontSize = 44.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Serif)
        Text(
            "选一批照片，取景会找出主体、拉直画面，再按你要的比例裁好。",
            color = QColors.muted, fontSize = 16.sp, lineHeight = 24.sp,
        )
        Button(onClick = onPick, modifier = Modifier.padding(top = 10.dp).heightIn(min = 52.dp)) {
            Text("选择照片", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Text("分析在手机上完成，照片不会上传。", color = QColors.muted, fontSize = 13.sp)
    }
}
