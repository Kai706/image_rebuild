package app.qujing.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qujing.data.PhotoViewModel
import app.qujing.data.Settings
import app.qujing.data.UpdateState
import app.qujing.data.Updater

/** 设置：Claude API 密钥、用哪个模型、检查更新。 */
@Composable
fun SettingsDialog(vm: PhotoViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    var key by remember { mutableStateOf(vm.settings.apiKey) }
    var model by remember { mutableStateOf(vm.settings.model) }
    val version = remember { Updater.currentVersion(context) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("设置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Claude API 密钥") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "密钥只保存在这台手机上。填了之后，每张照片会缩小后发给 Claude，由它决定怎么裁，费用记在这个密钥的账户上。不填则用手机上的本地算法。",
                    fontSize = 12.sp, lineHeight = 18.sp, color = QColors.muted,
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("默认是 ${Settings.DEFAULT_MODEL}。", fontSize = 12.sp, color = QColors.muted)
                OutlinedButton(onClick = { vm.checkUpdate(manual = true) }, modifier = Modifier.fillMaxWidth()) {
                    Text("检查更新（当前 $version）")
                }
                val update = UpdateState.text
                if (update != null) Text(update, fontSize = 12.sp, lineHeight = 18.sp, color = QColors.accent)
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.settings.apiKey = key
                vm.settings.model = model
                onClose()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("取消") }
        },
    )
}
