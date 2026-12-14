package app.qujing.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import app.qujing.engine.Pixels
import app.qujing.engine.Proposal
import app.qujing.engine.claudeImageSize
import app.qujing.engine.inscribed
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 读图、旋转裁剪、存相册。全部是同步函数，调用方负责放到后台线程。 */
object Imaging {
    /** 分析和屏幕显示用的预览图，最长边不超过这个值。导出时再读原图。 */
    const val PREVIEW_SIDE = 1280
    private const val THUMB_SIDE = 200
    private const val OPTION_SIDE = 420
    private const val MAX_FULL_SIDE = 8192
    const val ALBUM = "取景"

    class Decoded(val bitmap: Bitmap, val fullLongSide: Int)

    fun displayName(context: Context, uri: Uri): String {
        var name: String? = null
        try {
            val cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst() && !cursor.isNull(0)) name = cursor.getString(0)
                } finally {
                    cursor.close()
                }
            }
        } catch (e: Exception) {
            // 查不到文件名就用默认名
        }
        return name ?: "照片"
    }

    /** 读一张缩小的预览图。ImageDecoder 会按 EXIF 把方向转正。 */
    fun decodePreview(context: Context, uri: Uri): Decoded {
        var fullLong = 0
        val raw = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            fullLong = max(info.size.width, info.size.height)
            decoder.setTargetSampleSize(max(1, fullLong / PREVIEW_SIDE))
        }
        val k = min(1f, PREVIEW_SIDE.toFloat() / max(raw.width, raw.height))
        val bmp = if (k < 1f) {
            Bitmap.createScaledBitmap(raw, max(1, (raw.width * k).roundToInt()), max(1, (raw.height * k).roundToInt()), true)
        } else {
            raw
        }
        return Decoded(bmp, max(fullLong, max(bmp.width, bmp.height)))
    }

    /** 导出时读原图。特别大的图（最长边超过 8192）先按 1/2 读，免得内存不够。 */
    fun decodeFull(context: Context, uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val long = max(info.size.width, info.size.height)
            if (long > MAX_FULL_SIDE) decoder.setTargetSampleSize(2)
        }

    fun pixels(bitmap: Bitmap): Pixels {
        val w = bitmap.width
        val h = bitmap.height
        val out = IntArray(w * h)
        bitmap.getPixels(out, 0, w, 0, 0, w, h)
        return Pixels(w, h, out)
    }

    /**
     * 把 [src] 绕中心旋转 [deg] 度、取内接矩形，再从里面裁出 [rect]，画成 outW×outH。
     * [rect] 的坐标在「旋转并裁掉黑边后的图」里，单位和 src 的像素一样。
     */
    fun renderCrop(src: Bitmap, deg: Float, rect: RectF, outW: Int, outH: Int): Bitmap {
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val ins = inscribed(src.width.toDouble(), src.height.toDouble(), deg.toDouble())
        val k = outW / rect.width()
        canvas.scale(k, k)
        canvas.translate((ins.w / 2).toFloat() - rect.left, (ins.h / 2).toFloat() - rect.top)
        canvas.rotate(deg)
        canvas.drawBitmap(src, -src.width / 2f, -src.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /** 拉直后的整张图（预览分辨率），屏幕上显示和分析用的都是它。 */
    fun renderWork(preview: Bitmap, deg: Float): Bitmap {
        val ins = inscribed(preview.width.toDouble(), preview.height.toDouble(), deg.toDouble())
        val w = max(1, ins.w.roundToInt())
        val h = max(1, ins.h.roundToInt())
        return renderCrop(preview, deg, RectF(0f, 0f, ins.w.toFloat(), ins.h.toFloat()), w, h)
    }

    fun thumb(work: Bitmap): Bitmap {
        val k = min(1f, THUMB_SIDE.toFloat() / max(work.width, work.height))
        return Bitmap.createScaledBitmap(work, max(1, (work.width * k).roundToInt()), max(1, (work.height * k).roundToInt()), true)
    }

    class ClaudeImage(val jpeg: ByteArray, val width: Int, val height: Int)

    /**
     * 准备发给 Claude 的图：按 Claude 自己的缩放规则先缩好，它就不会再缩，
     * 返回的像素坐标可以直接除以这里的宽高换成比例。
     */
    fun claudeImage(work: Bitmap): ClaudeImage {
        val (w, h) = claudeImageSize(work.width, work.height)
        val sized = if (w == work.width && h == work.height) work else Bitmap.createScaledBitmap(work, w, h, true)
        val out = ByteArrayOutputStream()
        sized.compress(Bitmap.CompressFormat.JPEG, 88, out)
        return ClaudeImage(out.toByteArray(), sized.width, sized.height)
    }

    /** 一个方案裁出来的小图，给用户挑选时看。 */
    fun proposalPreview(work: Bitmap, p: Proposal): Bitmap {
        val x = (p.x * work.width).roundToInt().coerceIn(0, work.width - 1)
        val y = (p.y * work.height).roundToInt().coerceIn(0, work.height - 1)
        val w = (p.w * work.width).roundToInt().coerceIn(1, work.width - x)
        val h = (p.h * work.height).roundToInt().coerceIn(1, work.height - y)
        val cut = Bitmap.createBitmap(work, x, y, w, h)
        val k = min(1f, OPTION_SIDE.toFloat() / max(w, h))
        return if (k < 1f) Bitmap.createScaledBitmap(cut, max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt()), true) else cut
    }

    /** 按选中的方案从原图渲染最终输出，保持原图分辨率。 */
    fun renderOutput(full: Bitmap, deg: Float, p: Proposal): Bitmap {
        val ins = inscribed(full.width.toDouble(), full.height.toDouble(), deg.toDouble())
        val rect = RectF(
            (p.x * ins.w).toFloat(), (p.y * ins.h).toFloat(),
            ((p.x + p.w) * ins.w).toFloat(), ((p.y + p.h) * ins.h).toFloat(),
        )
        return renderCrop(full, deg, rect, max(1, rect.width().roundToInt()), max(1, rect.height().roundToInt()))
    }

    /** 存成新的 JPG，放进「图片/取景」。不改动原图。 */
    fun saveJpeg(context: Context, bitmap: Bitmap, displayName: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("无法在相册里创建文件")
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("无法写入文件")
            stream.use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) throw IOException("JPG 编码失败") }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
