package app.qujing

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import app.qujing.data.PhotoViewModel
import app.qujing.ui.HomeScreen
import app.qujing.ui.QujingTheme
import app.qujing.ui.ReviewScreen
import app.qujing.ui.SettingsDialog

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QujingTheme { App() }
        }
    }
}

@Composable
private fun App(vm: PhotoViewModel = viewModel()) {
    var showSettings by remember { mutableStateOf(false) }

    // 每次打开 App 自动查一次更新（6 小时内查过就跳过），有新版就直接下载安装
    LaunchedEffect(Unit) { vm.checkUpdate(manual = false) }

    // 系统照片选择器：不需要任何相册权限，用户选了哪几张，App 就只能读那几张
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(PhotoViewModel.MAX_PHOTOS),
    ) { uris -> if (uris.isNotEmpty()) vm.add(uris) }
    val pick = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    if (vm.photos.isEmpty()) {
        HomeScreen(hasKey = vm.hasKey, onPick = pick, onSettings = { showSettings = true })
    } else {
        ReviewScreen(vm = vm, onAdd = pick, onSettings = { showSettings = true })
    }
    if (showSettings) SettingsDialog(vm) { showSettings = false }
}
