package app.qujing.data

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.qujing.engine.Proposal
import app.qujing.engine.analyze
import app.qujing.engine.estimateTilt
import app.qujing.engine.isNewerVersion
import app.qujing.engine.localProposals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.max

enum class Status {
    /** 排队中，还没轮到 */
    PENDING,

    /** 正在读图，或者 Claude 正在看 */
    WORKING,

    /** 方案已经出来了 */
    READY,

    /** 出错了，原因在 [PhotoItem.error] */
    ERROR,
}

/** 一个可选的方案，连同它裁出来的小图。 */
class Option(val proposal: Proposal, val preview: Bitmap)

/** 一张照片的状态。大图不放在这里：只留缩略图和各方案的小图，省内存。 */
class PhotoItem(val id: Long, val uri: Uri) {
    var name by mutableStateOf("照片")
    var status by mutableStateOf(Status.PENDING)
    var error by mutableStateOf<String?>(null)
    var thumb by mutableStateOf<Bitmap?>(null)

    /** 拉直用的旋转角度（度），由本地算法测出。 */
    var deg = 0f

    /** 读图和拉直已经做完（之后重新出方案不用再测角度）。 */
    var loaded = false

    /** 拉直后的图在预览分辨率下的宽高，以及原图相对预览图的倍数。 */
    var workW = 1
    var workH = 1
    var fullScale = 1f

    var options by mutableStateOf<List<Option>>(emptyList())

    /** 选中了第几个方案；[SKIP] 表示这张不导出。默认选第一个，也就是最推荐的。 */
    var chosen by mutableIntStateOf(0)

    /** 方案是 Claude 给的（true）还是本地算法给的（false）。 */
    var byClaude by mutableStateOf(false)
    var subject by mutableStateOf("")

    val chosenProposal: Proposal? get() = options.getOrNull(chosen)?.proposal

    companion object {
        const val SKIP = -1
    }
}

class PhotoViewModel(app: Application) : AndroidViewModel(app) {
    val settings = Settings(app)
    val photos = mutableStateListOf<PhotoItem>()
    var currentId by mutableStateOf<Long?>(null)
        private set

    /** 当前这张照片拉直后的预览图。 */
    var work by mutableStateOf<Bitmap?>(null)
        private set
    private var workFor: Long? = null

    /** 正在导出时的进度文字；null 表示空闲。 */
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    private val decodeLock = Mutex()        // 读图和渲染一次只跑一个，免得同时占太多内存
    private val inFlight = Semaphore(2)     // 同时最多两张照片在处理（含等 Claude 回复）
    private var nextId = 1L
    private var updating = false
    private val ctx get() = getApplication<Application>()

    val current: PhotoItem? get() = photos.firstOrNull { it.id == currentId }
    val hasKey: Boolean get() = settings.apiKey.isNotBlank()

    fun add(uris: List<Uri>) {
        val room = max(0, MAX_PHOTOS - photos.size)
        if (uris.size > room) message = "一次最多处理 $MAX_PHOTOS 张，已添加前 $room 张。"
        val items = uris.take(room).map { PhotoItem(nextId++, it) }
        if (items.isEmpty()) return
        photos.addAll(items)
        if (current == null) currentId = items.first().id
        for (item in items) viewModelScope.launch { prepare(item, forceLocal = false, avoid = emptyList()) }
    }

    fun remove(item: PhotoItem) {
        photos.remove(item)
        if (currentId == item.id) {
            work = null
            workFor = null
            currentId = null
            photos.firstOrNull()?.let { select(it.id) }
        }
    }

    fun select(id: Long) {
        if (id == currentId) return
        currentId = id
        work = null
        workFor = null
        val item = current ?: return
        if (item.loaded) viewModelScope.launch { loadWork(item) }
    }

    /** 出错后重试；[local] 为 true 时不问 Claude，改用本地算法。 */
    fun retry(item: PhotoItem, local: Boolean) {
        if (item.status == Status.WORKING) return
        viewModelScope.launch { prepare(item, forceLocal = local, avoid = emptyList()) }
    }

    /** 对这组方案都不满意：让 Claude 再给一组不一样的。 */
    fun regenerate(item: PhotoItem) {
        if (item.status != Status.READY) return
        if (!hasKey) {
            message = "换一组方案需要 Claude。请先到设置里填 API 密钥。"
            return
        }
        val avoid = item.options.map { it.proposal }
        viewModelScope.launch { prepare(item, forceLocal = false, avoid = avoid) }
    }

    private class Loaded(val name: String, val fullScale: Float, val deg: Float, val work: Bitmap, val thumb: Bitmap)

    private class Unreadable : Exception()

    /** 处理一张照片：读图、拉直，然后请 Claude（或本地算法）出方案。 */
    private suspend fun prepare(item: PhotoItem, forceLocal: Boolean, avoid: List<Proposal>) {
        item.error = null
        item.status = Status.PENDING
        try {
            inFlight.withPermit {
                if (item in photos) compute(item, forceLocal, avoid)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Unreadable) {
            fail(item, "这张照片读不出来。换一张 JPG、PNG 或 WebP 试试。")
        } catch (e: ClaudeClient.ClaudeException) {
            fail(item, e.message ?: "Claude 没有给出结果。")
        } catch (e: IOException) {
            fail(item, "连不上 Claude。请检查网络后重试。")
        } catch (e: Throwable) {
            fail(item, "处理这张照片时出错了。")
        }
    }

    private fun fail(item: PhotoItem, why: String) {
        item.error = why
        item.status = Status.ERROR
    }

    private suspend fun compute(item: PhotoItem, forceLocal: Boolean, avoid: List<Proposal>) {
        item.status = Status.WORKING
        val key = settings.apiKey
        val model = settings.model
        val useClaude = !forceLocal && key.isNotBlank()

        // 1. 读预览图，测倾斜角并拉直。这一步始终在手机上做。
        val knownDeg = if (item.loaded) item.deg else null
        val loaded = decodeLock.withLock {
            withContext(Dispatchers.Default) {
                try {
                    val decoded = Imaging.decodePreview(ctx, item.uri)
                    val deg = knownDeg ?: (-estimateTilt(Imaging.pixels(decoded.bitmap)).angle).toFloat()
                    val w = Imaging.renderWork(decoded.bitmap, deg)
                    val scale = decoded.fullLongSide.toFloat() / max(decoded.bitmap.width, decoded.bitmap.height)
                    Loaded(Imaging.displayName(ctx, item.uri), scale, deg, w, Imaging.thumb(w))
                } catch (e: IOException) {
                    throw Unreadable()
                }
            }
        }
        item.name = loaded.name
        item.deg = loaded.deg
        item.fullScale = loaded.fullScale
        item.workW = loaded.work.width
        item.workH = loaded.work.height
        item.thumb = loaded.thumb
        item.loaded = true
        if (item.id == currentId) {
            work = loaded.work
            workFor = item.id
        }

        // 2. 出方案：有密钥就把拉直后的图发给 Claude，否则用本地算法
        val subject: String
        val proposals: List<Proposal>
        if (useClaude) {
            val image = withContext(Dispatchers.Default) { Imaging.claudeImage(loaded.work) }
            val answer = withContext(Dispatchers.IO) { ClaudeClient.propose(key, model, image.jpeg, image.width, image.height, avoid) }
            subject = answer.subject
            proposals = answer.proposals
        } else {
            subject = ""
            proposals = withContext(Dispatchers.Default) { localProposals(analyze(Imaging.pixels(loaded.work))) }
        }

        // 3. 给每个方案裁一张小图，供挑选
        val options = withContext(Dispatchers.Default) { proposals.map { Option(it, Imaging.proposalPreview(loaded.work, it)) } }
        item.subject = subject
        item.options = options
        item.chosen = 0
        item.byClaude = useClaude
        item.status = Status.READY
    }

    /** 切到另一张照片时，重新读它的预览图并拉直。 */
    private suspend fun loadWork(item: PhotoItem) {
        val deg = item.deg
        try {
            val w = decodeLock.withLock {
                withContext(Dispatchers.Default) { Imaging.renderWork(Imaging.decodePreview(ctx, item.uri).bitmap, deg) }
            }
            if (currentId == item.id) {
                work = w
                workFor = item.id
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            message = "这张照片读不出来了，可能已被删除。"
        }
    }

    private class ExportJob(val uri: Uri, val name: String, val deg: Float, val proposal: Proposal)

    /** 把每张照片选中的方案按原图分辨率导出到相册。标了「不导出」的跳过。 */
    fun export() {
        if (busy != null) return
        val jobs = photos.filter { it.status == Status.READY }.mapNotNull { item ->
            item.chosenProposal?.let { ExportJob(item.uri, item.name, item.deg, it) }
        }
        if (jobs.isEmpty()) return
        val total = jobs.size
        busy = "正在导出 0/$total"
        viewModelScope.launch {
            var done = 0
            var failed = 0
            withContext(Dispatchers.Default) {
                for (job in jobs) {
                    try {
                        val full = Imaging.decodeFull(ctx, job.uri)
                        val out = Imaging.renderOutput(full, job.deg, job.proposal)
                        val base = job.name.substringBeforeLast('.').ifBlank { "照片" }
                        Imaging.saveJpeg(ctx, out, "${base}_取景.jpg")
                        out.recycle()
                        full.recycle()
                        done++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        failed++
                    }
                    val text = "正在导出 ${done + failed}/$total"
                    withContext(Dispatchers.Main) { busy = text }
                }
            }
            busy = null
            message = if (failed == 0) {
                "已保存 $done 张到相册「${Imaging.ALBUM}」"
            } else {
                "已保存 $done 张，$failed 张没存成。"
            }
        }
    }

    /**
     * 检查更新。[manual] 为 false 是启动时的自动检查：6 小时内查过就不再查，查不到也不打扰；
     * 发现新版就直接下载并交给系统安装。
     */
    fun checkUpdate(manual: Boolean) {
        if (updating) return
        val version = Updater.currentVersion(ctx)
        if (Updater.isDevBuild(ctx)) {
            if (manual) UpdateState.text = "这是本机编译的调试版（$version），不参与自动更新。请安装 GitHub Releases 里的正式版。"
            return
        }
        val now = System.currentTimeMillis()
        if (!manual && now - settings.lastUpdateCheck < CHECK_INTERVAL_MS) return
        updating = true
        viewModelScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { Updater.latest() }
                settings.lastUpdateCheck = now
                if (release == null || !isNewerVersion(release.tag, version)) {
                    if (manual) UpdateState.text = "已经是最新版（$version）。"
                } else {
                    UpdateState.text = "发现新版本 ${release.tag}，正在下载…"
                    val file = withContext(Dispatchers.IO) { Updater.download(ctx, release.apkUrl) }
                    UpdateState.text = "正在安装 ${release.tag}…"
                    withContext(Dispatchers.IO) { Updater.install(ctx, file) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UpdateState.text = if (manual) "检查更新失败：${e.message ?: "网络错误"}" else null
            } finally {
                updating = false
            }
        }
    }

    companion object {
        const val MAX_PHOTOS = 50
        private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}
