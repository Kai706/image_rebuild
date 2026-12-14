package app.qujing

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import app.qujing.data.PhotoViewModel
import app.qujing.ui.EditorScreen
import app.qujing.ui.HomeScreen
import app.qujing.ui.QujingTheme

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
    // 系统照片选择器：不需要任何相册权限，用户选了哪几张，App 就只能读那几张
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(PhotoViewModel.MAX_PHOTOS),
    ) { uris -> if (uris.isNotEmpty()) vm.add(uris) }
    val pick = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    if (vm.photos.isEmpty()) HomeScreen(onPick = pick) else EditorScreen(vm = vm, onAdd = pick)
}
