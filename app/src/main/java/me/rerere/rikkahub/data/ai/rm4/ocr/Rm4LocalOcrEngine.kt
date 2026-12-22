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
import android.webkit.JavascriptInterface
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

data class Rm4LocalOcrResult(
    val text: String,
    val confidence: Int,
)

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
        val dataUrl = withContext(Dispatchers.IO) {
            runCatching { encodeImageForOcr(image) }
        }.getOrElse {
            Log.w(TAG, formatExceptionForLog("localOcr.encode", it))
            return Result.failure(IllegalStateException("图片解码失败"))
        }
        return withContext(Dispatchers.Main) {
            runCatching { runWebViewOcr(context.applicationContext, dataUrl) }
                .getOrElse {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    Result.failure(it)
                }
                .onFailure { Log.w(TAG, formatExceptionForLog("localOcr.webview", it)) }
        }
    }

    private fun encodeImageForOcr(file: File): String {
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
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, output)
        if (scaled !== oriented) scaled.recycle()
        oriented.recycle()
        val base64 = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        return "data:image/jpeg;base64,$base64"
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
    private suspend fun runWebViewOcr(context: Context, imageDataUrl: String): Result<Rm4LocalOcrResult> {
        val webView = WebView(context)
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
                val bridge = OcrBridge { payload ->
                    val parsed = runCatching {
                        val json = JSONObject(payload)
                        if (json.optBoolean("ok", false)) {
                            val text = json.optString("text", "").trim()
                            val confidence = json.optInt("confidence", 0).coerceIn(0, 100)
                            if (text.isBlank()) {
                                Result.failure<Rm4LocalOcrResult>(IllegalStateException("未识别到文字"))
                            } else {
                                Result.success(Rm4LocalOcrResult(text, confidence))
                            }
                        } else {
                            Result.failure<Rm4LocalOcrResult>(IllegalStateException("离线识别失败"))
                        }
                    }.getOrElse { Result.failure(it) }
                    finish(parsed)
                }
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
                webView.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse {
                        return servePackRequest(context, request.url.toString())
                            ?: forbidRequest()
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
                val html = buildLocalOcrHtml(imageDataUrl)
                webView.loadDataWithBaseURL("$LOCAL_ORIGIN/", html, "text/html", "utf-8", null)
            }
        }
        return result
            ?: Result.failure<Rm4LocalOcrResult>(IllegalStateException("离线识别超时"))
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

    internal fun buildLocalOcrHtml(imageDataUrl: String): String {
        val escapedData = imageDataUrl.replace("'", "\\'")
        return """
            <!doctype html>
            <html><head><meta charset="utf-8">
            <script src="$LOCAL_ORIGIN/pack/tesseract.min.js"></script>
            </head><body><script>
            (async function() {
              try {
                const worker = await Tesseract.createWorker('chi_sim', 1, {
                  workerPath: '$LOCAL_ORIGIN/pack/worker.min.js',
                  corePath: '$LOCAL_ORIGIN/pack/tesseract-core-simd-lstm.wasm.js',
                  langPath: '$LOCAL_ORIGIN/pack/tessdata',
                  gzip: true,
                  cacheMethod: 'none',
                  workerBlobURL: false
                });
                const result = await worker.recognize('$escapedData');
                await worker.terminate();
                RikkaMOcr.onResult(JSON.stringify({
                  ok: true,
                  text: result && result.data ? (result.data.text || '') : '',
                  confidence: result && result.data ? Math.round(result.data.confidence || 0) : 0
                }));
              } catch (e) {
                RikkaMOcr.onResult(JSON.stringify({ ok: false }));
              }
            })();
            </script></body></html>
        """.trimIndent()
    }
}
private class OcrBridge(
    private val callback: (String) -> Unit,
) {
    @JavascriptInterface
    fun onResult(payload: String) {
        callback(payload)
    }
}
