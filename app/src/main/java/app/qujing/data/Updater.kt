package app.qujing.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 更新过程中给用户看的一句话；null 表示没什么要说的。界面顶部的提示条读它。 */
object UpdateState {
    var text by mutableStateOf<String?>(null)
}

/**
 * 自动更新：从 GitHub Releases 找最新版，下载 APK，交给系统安装。
 *
 * 新旧两个 APK 必须用同一个密钥签名，系统才允许覆盖安装，所以只有 GitHub 上用固定密钥打出来的
 * 正式版之间能互相更新；本机调试版（版本号以 -dev 结尾）不参与。
 */
object Updater {
    private const val OWNER = "Kai706"
    private const val REPO = "image_rebuild"

    class Release(val tag: String, val apkUrl: String)

    fun currentVersion(context: Context): String =
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
        } catch (e: Exception) {
            "0"
        }

    fun isDevBuild(context: Context): Boolean = currentVersion(context).endsWith("-dev")

    /** 查最新的 Release。仓库里还没有 Release，或者最新的 Release 没带 APK 时返回 null。 */
    fun latest(): Release? {
        val conn = URL("https://api.github.com/repos/$OWNER/$REPO/releases/latest").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "qujing-android")
            val code = conn.responseCode
            if (code == 404) return null
            if (code !in 200..299) throw IOException("GitHub 返回了 $code")
            val json = JSONObject(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (a.optString("name").endsWith(".apk")) return Release(json.optString("tag_name"), a.optString("browser_download_url"))
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    /** 把 APK 下载到 App 自己的缓存目录。 */
    fun download(context: Context, url: String): File {
        val file = File(context.cacheDir, "update.apk")
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "qujing-android")
            if (conn.responseCode !in 200..299) throw IOException("下载失败（${conn.responseCode}）")
            conn.inputStream.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
        } finally {
            conn.disconnect()
        }
        if (file.length() < 100_000) throw IOException("下载到的文件不完整")
        return file
    }

    /**
     * 交给系统安装。Android 12 及以上，App 更新自己时可以申请免确认；系统不同意的话会回到
     * [InstallReceiver]，由它弹出系统的确认界面。第一次还需要用户允许「安装未知应用」。
     */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            session.openWrite("qujing.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallReceiver::class.java)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags = flags or PendingIntent.FLAG_MUTABLE
            session.commit(PendingIntent.getBroadcast(context, sessionId, intent, flags).intentSender)
        } catch (e: Exception) {
            session.abandon()
            throw e
        } finally {
            session.close()
        }
    }
}

/** 接收系统对安装请求的答复。 */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // 系统要用户点一下确认：把它给的确认界面打开
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirm)
                        UpdateState.text = "新版本已下载，请在弹出的窗口里确认安装。"
                    } catch (e: Exception) {
                        UpdateState.text = "新版本已下载，但没能打开安装确认界面。"
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> UpdateState.text = null
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                UpdateState.text = "更新没装上。" + if (why.isNotEmpty()) "系统的说法：$why" else ""
            }
        }
    }
}
