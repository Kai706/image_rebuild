package app.qujing.data

import android.util.Base64
import app.qujing.engine.Proposal
import app.qujing.engine.distinctProposals
import app.qujing.engine.proposalFromPixels
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/**
 * 把一张照片发给 Claude，让它决定怎么裁。直接调 Claude 的 Messages API，不经过任何中间服务器。
 * 同步函数，调用方负责放到后台线程。
 */
object ClaudeClient {
    private const val ENDPOINT = "https://api.anthropic.com/v1/messages"
    private const val API_VERSION = "2023-06-01"

    class ClaudeException(message: String) : Exception(message)

    class Answer(val subject: String, val proposals: List<Proposal>)

    /**
     * @param jpeg 已经按 Claude 的规则缩好尺寸的 JPG（见 engine 的 claudeImageSize），宽高是 [width]×[height]
     * @param avoid 之前给过的方案；「换一组」时带上，让 Claude 给不一样的
     */
    fun propose(apiKey: String, model: String, jpeg: ByteArray, width: Int, height: Int, avoid: List<Proposal>): Answer {
        val image = JSONObject().put("type", "image").put(
            "source",
            JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)),
        )
        val text = JSONObject().put("type", "text").put("text", prompt(width, height, avoid))
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 4096)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONArray().put(image).put(text))))

        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20_000
            conn.readTimeout = 180_000
            conn.doOutput = true
            conn.setRequestProperty("x-api-key", apiKey)
            conn.setRequestProperty("anthropic-version", API_VERSION)
            conn.setRequestProperty("content-type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw ClaudeException(errorText(code, response))
            return parse(response, width, height)
        } finally {
            conn.disconnect()
        }
    }

    private fun prompt(width: Int, height: Int, avoid: List<Proposal>): String {
        val sb = StringBuilder()
        sb.append("这是一张照片，尺寸是 ").append(width).append("×").append(height).append(" 像素，画面已经拉直。\n")
        sb.append("你是一位摄影编辑，请决定这张照片怎样裁剪最好看。\n\n")
        sb.append("给出 3 个明显不同的裁剪方案，按你的推荐程度从高到低排列。长宽比完全由你决定，不必是常见比例。")
        sb.append("可以考虑：主体放在哪里、要不要留白、去掉哪些干扰物、横构图还是竖构图。")
        sb.append("如果原图的构图已经很好，其中一个方案可以只做很小的收紧。\n\n")
        sb.append("要求：\n")
        sb.append("- 不要切到主体；有人物时不要切在头顶、下巴或关节处。\n")
        sb.append("- 每个方案的宽和高都不小于原图对应边的 30%。\n")
        sb.append("- 坐标用这张图的绝对像素坐标：原点在左上角，x 向右，y 向下。\n\n")
        if (avoid.isNotEmpty()) {
            sb.append("下面这些方案已经给过了，请给出和它们明显不同的新方案：\n")
            for (p in avoid) {
                sb.append("- [").append((p.x * width).roundToInt()).append(", ").append((p.y * height).roundToInt()).append(", ")
                    .append(((p.x + p.w) * width).roundToInt()).append(", ").append(((p.y + p.h) * height).roundToInt()).append("]\n")
            }
            sb.append("\n")
        }
        sb.append("只输出一个 JSON 对象，不要任何其他文字，格式如下：\n")
        sb.append("{\"subject\":\"主体是什么，10 个字以内\",\"proposals\":[{\"box\":[x1,y1,x2,y2],\"title\":\"方案名，8 个字以内\",\"reason\":\"为什么这样裁，40 个字以内\"}]}\n")
        sb.append("其中 box 是裁剪框的左上角 (x1,y1) 和右下角 (x2,y2)。")
        return sb.toString()
    }

    private fun parse(response: String, width: Int, height: Int): Answer {
        val text = StringBuilder()
        try {
            val content = JSONObject(response).optJSONArray("content")
            if (content != null) {
                for (i in 0 until content.length()) {
                    val block = content.optJSONObject(i) ?: continue
                    if (block.optString("type") == "text") text.append(block.optString("text"))
                }
            }
        } catch (e: JSONException) {
            throw ClaudeException("Claude 的回复读不懂")
        }
        val start = text.indexOf("{")
        val end = text.lastIndexOf("}")
        if (start < 0 || end <= start) throw ClaudeException("Claude 没有按约定的格式回复，可以再试一次")
        val obj = try {
            JSONObject(text.substring(start, end + 1))
        } catch (e: JSONException) {
            throw ClaudeException("Claude 的回复格式有误，可以再试一次")
        }
        val list = ArrayList<Proposal>()
        val arr = obj.optJSONArray("proposals")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val box = p.optJSONArray("box") ?: continue
                if (box.length() < 4) continue
                val made = proposalFromPixels(
                    box.optDouble(0), box.optDouble(1), box.optDouble(2), box.optDouble(3),
                    width, height, p.optString("title"), p.optString("reason"),
                )
                if (made != null) list.add(made)
            }
        }
        val out = distinctProposals(list)
        if (out.isEmpty()) throw ClaudeException("Claude 没有给出可用的裁剪方案，可以再试一次")
        return Answer(obj.optString("subject"), out)
    }

    private fun errorText(code: Int, response: String): String {
        val detail = try {
            JSONObject(response).optJSONObject("error")?.optString("message") ?: ""
        } catch (e: JSONException) {
            ""
        }
        return when {
            code == 401 -> "API 密钥无效，请到设置里检查。"
            code == 403 -> "这个 API 密钥没有权限使用所选的模型。"
            code == 404 -> "找不到这个模型，请到设置里检查模型名。"
            code == 429 -> "请求太频繁，或者账户额度用完了。稍后再试。"
            code >= 500 -> "Claude 服务暂时繁忙，稍后再试。"
            else -> "请求失败（$code）" + if (detail.isNotEmpty()) "：$detail" else ""
        }
    }
}
