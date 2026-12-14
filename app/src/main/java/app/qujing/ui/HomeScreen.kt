package app.qujing.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomeScreen(hasKey: Boolean, onPick: () -> Unit, onSettings: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(QColors.bg).systemBarsPadding().padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        UpdateBar()
        Text("取景", color = QColors.ink, fontSize = 44.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Serif)
        Text(
            "选一批照片。每张照片 AI 会给出两三个裁剪方案，你挑一个就行。",
            color = QColors.muted, fontSize = 16.sp, lineHeight = 24.sp,
        )
        Button(onClick = onPick, modifier = Modifier.padding(top = 10.dp).heightIn(min = 52.dp)) {
            Text("选择照片", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(onClick = onSettings, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("设置")
        }
        Text(
            if (hasKey) {
                "由 Claude 看图决定怎么裁。照片会缩小后发给 Claude，按次计费。"
            } else {
                "还没有填 Claude API 密钥，现在用的是手机上的本地算法。到设置里填上密钥，才是由 Claude 看图决定。"
            },
            color = QColors.muted, fontSize = 13.sp, lineHeight = 20.sp,
        )
    }
}
