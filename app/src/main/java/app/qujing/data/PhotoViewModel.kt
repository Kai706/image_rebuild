package app.qujing.data

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.qujing.engine.Analysis
import app.qujing.engine.Crop
import app.qujing.engine.Rule
import app.qujing.engine.analyze
import app.qujing.engine.bestCrop
import app.qujing.engine.estimateTilt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max

/** 一个输出比例。[aspect] 是宽 / 高，null 表示保持原图比例。 */
class RatioDef(val key: String, val name: String, val hint: String, val aspect: Double?) {
    val fileTag: String get() = if (aspect == null) "原比例" else key.replace(':', 'x')
}

val RATIOS = listOf(
    RatioDef("orig", "原图", "只拉直和收紧，不改长宽比", null),
    RatioDef("1:1", "1:1", "方形 · 头像、九宫格", 1.0),
    RatioDef("4:5", "4:5", "竖图 · Instagram 帖子", 4.0 / 5),
    RatioDef("3:4", "3:4", "竖图 · 小红书、朋友圈", 3.0 / 4),
    RatioDef("9:16", "9:16", "全屏竖图 · 壁纸、封面", 9.0 / 16),
    RatioDef("3:2", "3:2", "横图 · 6 寸冲印", 3.0 / 2),
    RatioDef("16:9", "16:9", "横屏 · 桌面、视频封面", 16.0 / 9),
)

enum class Status { PENDING, READY, ERROR }

/** 一张照片的状态。大图不放在这里：只留缩略图和分析结果，省内存。 */
class PhotoItem(val id: Long, val uri: Uri) {
    var name by mutableStateOf("照片")
    var status by mutableStateOf(Status.PENDING)
    var thumb by mutableStateOf<Bitmap?>(null)

    /** 算法测出的倾斜角；自动拉直就是旋转它的相反数。 */
    var tiltAngle = 0.0

    /** 当前的旋转角度（度）。拖滑杆时立即变，松手后才重新分析。 */
    var deg by mutableStateOf(0f)
    var analysis: Analysis? = null

    /** 每重新分析一次加一，界面据此重算裁剪框。 */
    var analysisVersion by mutableIntStateOf(0)

    /** 拉直后的图在预览分辨率下的宽高，以及原图相对预览图的倍数。 */
    var workW = 1
    var workH = 1
    var fullScale = 1f

    /** 用户手动拖过的裁剪框，按比例的 key 存。没拖过的比例用算法结果。 */
    val manual = mutableStateMapOf<String, Crop>()
}

class PhotoViewModel(app: Application) : AndroidViewModel(app) {
    val photos = mutableStateListOf<PhotoItem>()
    var currentId by mutableStateOf<Long?>(null)
        private set

    /** 当前这张照片拉直后的预览图，以及它是按哪个角度渲染的。 */
    var work by mutableStateOf<Bitmap?>(null)
        private set
    var workDeg by mutableStateOf(0f)
        private set

    var ratioKey by mutableStateOf("4:5")
    var rule by mutableStateOf(Rule.AUTO)
    var tight by mutableStateOf(0.35f)
    val exportKeys = mutableStateListOf("1:1", "4:5", "9:16")

    /** 导出时最长边的上限，0 表示保持原图分辨率。 */
    var outSide by mutableIntStateOf(0)

    /** 正在导出时的进度文字；null 表示空闲。 */
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    private val lock = Mutex()          // 读图和分析一次只跑一个，免得同时占太多内存
    private var nextId = 1L
    private var preview: Bitmap? = null // 当前这张的预览图，调角度时复用
    private var previewFor: Long? = null
    private val ctx get() = getApplication<Application>()

    val current: PhotoItem? get() = photos.firstOrNull { it.id == currentId }

    fun add(uris: List<Uri>) {
        val room = max(0, MAX_PHOTOS - photos.size)
        if (uris.size > room) message = "一次最多处理 $MAX_PHOTOS 张，已添加前 $room 张。"
        val items = uris.take(room).map { PhotoItem(nextId++, it) }
        if (items.isEmpty()) return
        photos.addAll(items)
        if (current == null) currentId = items.first().id
        viewModelScope.launch { for (item in items) prepare(item) }
    }

    fun remove(item: PhotoItem) {
        photos.remove(item)
        if (currentId == item.id) {
            work = null
            currentId = null
            photos.firstOrNull()?.let { select(it.id) }
        }
    }

    fun select(id: Long) {
        if (id == currentId) return
        currentId = id
        work = null
        val item = current ?: return
        if (item.status == Status.READY) viewModelScope.launch { loadWork(item) }
    }

    private class Prepared(val name: String, val decoded: Imaging.Decoded, val tilt: Double, val deg: Float, val work: Bitmap, val analysis: Analysis, val thumb: Bitmap)

    /** 第一次处理一张照片：读预览图、测倾斜、拉直、找主体。 */
    private suspend fun prepare(item: PhotoItem) {
        try {
            val p = lock.withLock {
                withContext(Dispatchers.Default) {
                    val decoded = Imaging.decodePreview(ctx, item.uri)
                    val tilt = estimateTilt(Imaging.pixels(decoded.bitmap)).angle
                    val deg = (-tilt).toFloat()
                    val w = Imaging.renderWork(decoded.bitmap, deg)
                    Prepared(Imaging.displayName(ctx, item.uri), decoded, tilt, deg, w, analyze(Imaging.pixels(w)), Imaging.thumb(w))
                }
            }
            if (item !in photos) return
            item.name = p.name
            item.tiltAngle = p.tilt
            item.deg = p.deg
            item.fullScale = p.decoded.fullLongSide.toFloat() / max(p.decoded.bitmap.width, p.decoded.bitmap.height)
            applyAnalysis(item, p.work, p.analysis, p.thumb)
            item.status = Status.READY
            if (item.id == currentId) showWork(item, p.decoded.bitmap, p.work, p.deg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            item.status = Status.ERROR
        }
    }

    private fun applyAnalysis(item: PhotoItem, w: Bitmap, analysis: Analysis, thumb: Bitmap) {
        item.analysis = analysis
        item.workW = w.width
        item.workH = w.height
        item.thumb = thumb
        item.manual.clear()
        item.analysisVersion++
    }

    private fun showWork(item: PhotoItem, p: Bitmap, w: Bitmap, deg: Float) {
        preview = p
        previewFor = item.id
        work = w
        workDeg = deg
    }

    /** 切到另一张照片时，重新读它的预览图并拉直。 */
    private suspend fun loadWork(item: PhotoItem) {
        val deg = item.deg
        try {
            val (p, w) = lock.withLock {
                withContext(Dispatchers.Default) {
                    val p = Imaging.decodePreview(ctx, item.uri).bitmap
                    p to Imaging.renderWork(p, deg)
                }
            }
            if (currentId == item.id && item.deg == deg) showWork(item, p, w, deg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            message = "这张照片读不出来了，可能已被删除。"
        }
    }

    /** 换一个旋转角度：重新拉直、重新找主体。手动拖过的裁剪框会被清掉，因为画面变了。 */
    fun applyDeg(item: PhotoItem, deg: Float) {
        item.deg = deg
        val cached = if (previewFor == item.id) preview else null
        viewModelScope.launch {
            try {
                val (p, w, a) = lock.withLock {
                    withContext(Dispatchers.Default) {
                        val p = cached ?: Imaging.decodePreview(ctx, item.uri).bitmap
                        val w = Imaging.renderWork(p, deg)
                        Triple(p, w, analyze(Imaging.pixels(w)))
                    }
                }
                if (item.deg != deg || item !in photos) return@launch   // 期间又改了角度，以最新的为准
                applyAnalysis(item, w, a, Imaging.thumb(w))
                if (currentId == item.id) showWork(item, p, w, deg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "调整角度时出错了。"
            }
        }
    }

    /** 按当前的构图方式和松紧，给某张照片在某个比例下现算一个裁剪框。 */
    fun autoCrop(item: PhotoItem, ratio: RatioDef): Crop? {
        val an = item.analysis ?: return null
        return bestCrop(an, ratio.aspect, rule, tight.toDouble())
    }

    private class ExportJob(val uri: Uri, val name: String, val deg: Float, val analysis: Analysis, val manual: Map<String, Crop>)

    fun export() {
        if (busy != null) return
        val ratios = RATIOS.filter { it.key in exportKeys }
        val jobs = photos.filter { it.status == Status.READY && it.analysis != null }
            .map { ExportJob(it.uri, it.name, it.deg, it.analysis!!, it.manual.toMap()) }
        if (jobs.isEmpty() || ratios.isEmpty()) return
        val total = jobs.size * ratios.size
        val rule = rule
        val tight = tight.toDouble()
        val limit = outSide
        busy = "正在裁剪 0/$total"
        viewModelScope.launch {
            var done = 0
            var failed = 0
            withContext(Dispatchers.Default) {
                for (job in jobs) {
                    var doneHere = 0
                    try {
                        val full = Imaging.decodeFull(ctx, job.uri)
                        val base = job.name.substringBeforeLast('.').ifBlank { "照片" }
                        for (r in ratios) {
                            val crop = job.manual[r.key] ?: bestCrop(job.analysis, r.aspect, rule, tight)
                            val out = Imaging.renderOutput(full, job.deg, crop, limit)
                            Imaging.saveJpeg(ctx, out, "${base}_${r.fileTag}.jpg")
                            out.recycle()
                            doneHere++
                            done++
                            val text = "正在裁剪 $done/$total"
                            withContext(Dispatchers.Main) { busy = text }
                        }
                        full.recycle()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        failed += ratios.size - doneHere
                    }
                }
            }
            busy = null
            message = if (failed == 0) {
                "已保存 $done 张到相册「${Imaging.ALBUM}」"
            } else {
                "已保存 $done 张，$failed 张没存成。照片太大时可以改用较小的导出尺寸。"
            }
        }
    }

    companion object {
        const val MAX_PHOTOS = 50
    }
}
