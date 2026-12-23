package me.rerere.rikkahub.data.ai.rm4.ocr

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.common.util.formatExceptionForLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val TAG = "Rm4LocalOcr"
private const val LOCAL_ORIGIN = "https://appassets.androidplatform.net"
private const val MAX_IMAGE_EDGE = 2048
private const val OCR_TIMEOUT_MS = 90_000L

data class Rm4LocalOcrLine(
    val text: String,
    val confidence: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

data class Rm4LocalOcrResult(
    val text: String,
    val confidence: Int,
    val lines: List<Rm4LocalOcrLine> = emptyList(),
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)

internal object Rm4OcrFusionPolicy {
    const val MIN_LOCAL_CONFIDENCE = 60
    fun needsRemoteVision(confidence: Int): Boolean = confidence in 0 until MIN_LOCAL_CONFIDENCE
}

/**
 * loadDataWithBaseURL 会把主文档作为 `data:text/html` 请求送入 shouldInterceptRequest；
 * 若连同 data/about/blob 一起 403，页面会变成空白（桥接存在但 Tesseract/入口都不存在）。
 * 这里只放行 WebView 自身产生的本地 scheme；`https://appassets.androidplatform.net/pack/`
 * 由 [Rm4LocalOcrEngine.servePackRequest] 单独校验并读取白名单资源，其它请求仍返回 403。
 */
internal fun isWebViewLocalScheme(url: String): Boolean =
    url.startsWith("data:") || url.startsWith("about:") || url.startsWith("blob:")

/**
 * 用 WebView 承载已下载的 tesseract.js 资源包完成完全离线 OCR。
 * 页面只能通过 [LocalPackClient] 读取白名单内的资源包文件，任何其他网络请求一律拒绝，
 * 不加载远程脚本，不授予文件/系统访问权限。
 */
object Rm4LocalOcrEngine {
    suspend fun recognize(context: Context, image: File): Result<Rm4LocalOcrResult> {
        if (!Rm4OcrPackManager.isInstalled(context)) {
            return Result.failure(IllegalStateException("离线 OCR 资源包未安装"))
        }
        if (!image.isFile) {
            return Result.failure(IllegalStateException("图片文件不存在"))
        }
        val encoded = withContext(Dispatchers.IO) {
            runCatching { encodeImageForOcr(image) }
        }.getOrElse {
            Log.w(TAG, formatExceptionForLog("localOcr.encode", it))
            return Result.failure(IllegalStateException("图片解码失败"))
        }
        return withContext(Dispatchers.Main) {
            runCatching { runWebViewOcr(context.applicationContext, encoded) }
                .getOrElse {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    Result.failure(it)
                }
                .onFailure { Log.w(TAG, formatExceptionForLog("localOcr.webview", it)) }
        }
    }

    private data class EncodedOcrImage(
        val dataUrl: String,
        val width: Int,
        val height: Int,
    )

    private fun encodeImageForOcr(file: File): EncodedOcrImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "invalid image" }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_EDGE * 2) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw IllegalStateException("decode failed")
        val oriented = applyExifOrientation(file, decoded)
        val longest = maxOf(oriented.width, oriented.height)
        val scaled = if (longest > MAX_IMAGE_EDGE) {
            val ratio = MAX_IMAGE_EDGE.toFloat() / longest
            Bitmap.createScaledBitmap(
                oriented,
                (oriented.width * ratio).toInt().coerceAtLeast(1),
                (oriented.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            oriented
        }
        val outputWidth = scaled.width
        val outputHeight = scaled.height
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, output)
        if (scaled !== oriented) scaled.recycle()
        oriented.recycle()
        val base64 = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        return EncodedOcrImage(
            dataUrl = "data:image/jpeg;base64,$base64",
            width = outputWidth,
            height = outputHeight,
        )
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) {
            return bitmap
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runWebViewOcr(context: Context, encoded: EncodedOcrImage): Result<Rm4LocalOcrResult> {
        val webView = WebView(context)
        val diagnostics = java.util.concurrent.CopyOnWriteArrayList<String>()
        fun mark(stage: String) {
            if (diagnostics.size > 24) runCatching { diagnostics.removeAt(0) }
            diagnostics.add(stage.take(140))
        }
        fun diagnosticsText(): String = runCatching { diagnostics.joinToString(" | ").takeLast(700) }.getOrDefault("")
        val result = withTimeoutOrNull(OCR_TIMEOUT_MS) {
            suspendCancellableCoroutine<Result<Rm4LocalOcrResult>> { continuation ->
                val finished = AtomicBoolean(false)
                val mainHandler = Handler(Looper.getMainLooper())
                fun finish(value: Result<Rm4LocalOcrResult>) {
                    if (!finished.compareAndSet(false, true)) return
                    mainHandler.post {
                        runCatching { webView.stopLoading() }
                        runCatching { webView.destroy() }
                        if (continuation.isActive) continuation.resume(value)
                    }
                }
                val bridge = OcrBridge(
                    stageSink = { stage -> mark("js:$stage") },
                    resultSink = { payload ->
                        mark("bridge-result")
                        finish(parseLocalOcrPayload(payload, encoded.width, encoded.height))
                    },
                )
                webView.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    databaseEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    builtInZoomControls = false
                    displayZoomControls = false
                    cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                }
                webView.addJavascriptInterface(bridge, "RikkaMOcr")
                webView.webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        mark("console:${consoleMessage?.message()?.take(100)}")
                        return true
                    }
                }
                webView.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? {
                        val url = request.url.toString()
                        mark("request:${url.takeLast(48)}")
                        if (isWebViewLocalScheme(url)) return null
                        return servePackRequest(context, url)
                            ?: forbidRequest()
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        mark("page-started")
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        mark("page-finished")
                        val probeAndRun = """
                            (function() {
                              var b = (typeof RikkaMOcr !== 'undefined');
                              var t = (typeof Tesseract !== 'undefined');
                              var f = (typeof window.__rm4OcrRun === 'function');
                              try { if (b) RikkaMOcr.onStage('eval:bridge=' + b + ',tess=' + t + ',fn=' + f); } catch (e) {}
                              if (f) {
                                try { window.__rm4OcrRun(); }
                                catch (e) { try { if (b) RikkaMOcr.onStage('run-throw:' + e.message); } catch (_) {} }
                              }
                              return 'bridge=' + b + ',tess=' + t + ',fn=' + f;
                            })()
                        """.trimIndent()
                        view?.evaluateJavascript(probeAndRun) { value -> mark("eval-result:$value") }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: android.webkit.WebResourceError?,
                    ) {
                        mark("page-error:${error?.errorCode}")
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        mark("http-error:${errorResponse?.statusCode}:${request?.url?.lastPathSegment}")
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean = true
                }
                continuation.invokeOnCancellation {
                    mainHandler.post {
                        runCatching { webView.stopLoading() }
                        runCatching { webView.destroy() }
                    }
                }
                val html = buildLocalOcrHtml(encoded.dataUrl, encoded.width, encoded.height)
                runCatching { webView.onResume() }
                runCatching { webView.resumeTimers() }
                webView.loadDataWithBaseURL("$LOCAL_ORIGIN/", html, "text/html", "utf-8", null)
            }
        }
        return result
            ?: Result.failure<Rm4LocalOcrResult>(
                IllegalStateException("离线识别超时（${diagnosticsText().take(700)}）")
            )
    }

    private fun servePackRequest(context: Context, url: String): WebResourceResponse? {
        if (!url.startsWith("$LOCAL_ORIGIN/pack/")) return null
        val relative = url.removePrefix("$LOCAL_ORIGIN/pack/").substringBefore('?').substringBefore('#')
        val file = Rm4OcrPackManager.packFile(context, relative) ?: return forbidRequest()
        if (!file.isFile) return forbidRequest()
        val mime = Rm4OcrPackSpec.files.firstOrNull { it.path == relative }?.mime ?: "application/octet-stream"
        return WebResourceResponse(mime, null, file.inputStream())
    }

    private fun forbidRequest(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Forbidden",
        emptyMap(),
        ByteArrayInputStream(ByteArray(0)),
    )

    internal fun parseLocalOcrPayload(
        payload: String,
        imageWidth: Int = 0,
        imageHeight: Int = 0,
    ): Result<Rm4LocalOcrResult> = runCatching {
        val json = JSONObject(payload)
        if (!json.optBoolean("ok", false)) error("离线识别失败")
        val text = json.optString("text", "").trim()
        val confidence = json.optInt("confidence", 0).coerceIn(0, 100)
        if (text.isBlank()) error("未识别到文字")
        val lines = mutableListOf<Rm4LocalOcrLine>()
        val array: JSONArray? = json.optJSONArray("lines")
        if (array != null) {
            for (index in 0 until minOf(array.length(), 300)) {
                val item = array.optJSONObject(index) ?: continue
                val lineText = item.optString("text", "").trim().take(500)
                if (lineText.isBlank()) continue
                val bbox = item.optJSONArray("bbox")
                val left = bbox?.optInt(0, 0)?.coerceAtLeast(0) ?: 0
                val top = bbox?.optInt(1, 0)?.coerceAtLeast(0) ?: 0
                val right = bbox?.optInt(2, 0)?.coerceAtLeast(left) ?: left
                val bottom = bbox?.optInt(3, 0)?.coerceAtLeast(top) ?: top
                lines += Rm4LocalOcrLine(
                    text = lineText,
                    confidence = item.optInt("confidence", 0).coerceIn(0, 100),
                    left = if (imageWidth > 0) left.coerceAtMost(imageWidth) else left,
                    top = if (imageHeight > 0) top.coerceAtMost(imageHeight) else top,
                    right = if (imageWidth > 0) right.coerceAtMost(imageWidth) else right,
                    bottom = if (imageHeight > 0) bottom.coerceAtMost(imageHeight) else bottom,
                )
            }
        }
        Rm4LocalOcrResult(
            text = text.take(20_000),
            confidence = confidence,
            lines = lines,
            imageWidth = imageWidth.coerceAtLeast(0),
            imageHeight = imageHeight.coerceAtLeast(0),
        )
    }

    internal fun buildLocalOcrHtml(
        imageDataUrl: String,
        imageWidth: Int = 0,
        imageHeight: Int = 0,
    ): String {
        val escapedData = imageDataUrl.replace("'", "\\'")
        return """
            <!doctype html>
            <html><head><meta charset="utf-8">
            <script>try { if (typeof RikkaMOcr !== 'undefined') RikkaMOcr.onStage('head-bridge'); } catch (e) {}</script>
            <script src="$LOCAL_ORIGIN/pack/tesseract.min.js"></script>
            </head><body><script>
            window.__rm4OcrRun = async function() {
              if (window.__rm4OcrStarted) return;
              window.__rm4OcrStarted = true;
              try {
                RikkaMOcr.onStage('inline-start');
                const worker = await Tesseract.createWorker('chi_sim', 1, {
                  workerPath: '$LOCAL_ORIGIN/pack/worker.min.js',
                  corePath: '$LOCAL_ORIGIN/pack/tesseract-core-simd-lstm.wasm.js',
                  langPath: '$LOCAL_ORIGIN/pack/tessdata',
                  gzip: true,
                  cacheMethod: 'none',
                  workerBlobURL: false
                });
                RikkaMOcr.onStage('worker-created');
                const result = await worker.recognize('$escapedData', {}, { blocks: true, text: true });
                RikkaMOcr.onStage('recognized');
                await worker.terminate();
                const data = result && result.data ? result.data : null;
                const lines = [];
                if (data) {
                  if (Array.isArray(data.lines) && data.lines.length) {
                    for (const line of data.lines) lines.push(line);
                  } else if (Array.isArray(data.blocks)) {
                    for (const block of data.blocks) {
                      for (const paragraph of (block.paragraphs || [])) {
                        for (const line of (paragraph.lines || [])) lines.push(line);
                      }
                    }
                  }
                }
                const compactLines = lines.slice(0, 300).map((line) => ({
                  text: (line.text || '').trim(),
                  confidence: Math.round(line.confidence || 0),
                  bbox: line.bbox ? [line.bbox.x0 || 0, line.bbox.y0 || 0, line.bbox.x1 || 0, line.bbox.y1 || 0] : [0, 0, 0, 0]
                })).filter((line) => line.text.length > 0);
                RikkaMOcr.onResult(JSON.stringify({
                  ok: true,
                  text: data ? (data.text || '') : '',
                  confidence: data ? Math.round(data.confidence || 0) : 0,
                  lines: compactLines,
                  width: $imageWidth,
                  height: $imageHeight
                }));
              } catch (e) {
                try { RikkaMOcr.onStage('error:' + (e && e.message ? e.message : String(e)).slice(0, 100)); } catch (_) {}
                try { RikkaMOcr.onResult(JSON.stringify({ ok: false })); } catch (_) {}
              }
            };
            </script></body></html>
        """.trimIndent()
    }
}
class OcrBridge(
    private val stageSink: (String) -> Unit,
    private val resultSink: (String) -> Unit,
) {
    @JavascriptInterface
    fun onStage(stage: String?) {
        runCatching { stageSink(stage.orEmpty().take(120)) }
    }

    @JavascriptInterface
    fun onResult(payload: String?) {
        runCatching { resultSink(payload.orEmpty()) }
    }
}
