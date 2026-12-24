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
import android.webkit.RenderProcessGoneDetail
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val TAG = "Rm4LocalOcr"
private const val MAX_IMAGE_EDGE = 2048
private const val OCR_TIMEOUT_MS = 90_000L
private const val DEFAULT_LOCAL_ORIGIN = "http://127.0.0.1:1/ocr/"
private const val MAX_DIAGNOSTICS = 28

private val OCR_ERROR_CODE = Regex("[A-Z][A-Z0-9_]{1,47}")
private val OCR_ERROR_STAGE = Regex("[a-z][a-z0-9-]{0,31}")
private val DATA_URL_PAYLOAD = Regex("data:[^,\\s\"]+,[A-Za-z0-9+/=]{16,}", RegexOption.IGNORE_CASE)
private val LOOPBACK_LOCATION = Regex("http://127\\.0\\.0\\.1:\\d+/[0-9a-f]{16,}/?")
private val SECRET_QUERY = Regex("([?&](?:token|key|api_key|sig|signature|auth|access_token)=)[^&\\s\"']+", RegexOption.IGNORE_CASE)
private val LONG_OPAQUE_RUN = Regex("[A-Za-z0-9+/=_-]{80,}")
private val CONTROL_WHITESPACE = Regex("[\\u0000-\\u001F\\u007F]+")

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
 * loadDataWithBaseURL/错误页面可能产生 data:/about:/blob: 本地 scheme；这些不能交给网络栈。
 * 其余请求还必须匹配当前 OCR 引擎的回环源，外部网络地址（含任意 127.0.0.1 端口）一律拒绝。
 */
internal fun isWebViewLocalScheme(url: String): Boolean =
    url.startsWith("data:") || url.startsWith("about:") || url.startsWith("blob:")

internal fun isAllowedOcrWebUrl(url: String, localOrigin: String): Boolean {
    if (isWebViewLocalScheme(url)) return true
    val origin = localOrigin.trimEnd('/')
    return origin.isNotEmpty() && (url == origin || url.startsWith("$origin/"))
}

/** 对阶段诊断做长度限制与敏感信息脱敏，保留 Worker/WASM/语言模型/识别/回调失败原因。 */
internal fun sanitizeOcrDiagnostic(raw: String?, maxLength: Int = 240): String {
    var text = raw.orEmpty()
    text = DATA_URL_PAYLOAD.replace(text, "data:<redacted>")
    text = LOOPBACK_LOCATION.replace(text, "local-pack/")
    text = SECRET_QUERY.replace(text) { match -> "${match.groupValues[1]}<redacted>" }
    text = LONG_OPAQUE_RUN.replace(text, "<blob>")
    text = CONTROL_WHITESPACE.replace(text, " ")
    text = text.replace(Regex("\\s+"), " ").trim()
    return text.take(maxLength.coerceAtLeast(16))
}

/**
 * 用 WebView 承载本地资源包里的 tesseract.js 在断网环境完成 OCR。
 *
 * WebView 的 shouldInterceptRequest 对 Web Worker 的脚本/语言模型请求并不可靠，真实
 * Tesseract Worker 会走系统网络栈并因 appassets 域名无法解析而失败；因此页面与资源改由
 * [Rm4OcrLoopbackServer] 仅在 127.0.0.1 随机端口 + 随机路径前缀下同源提供，WebView 再通过
 * shouldInterceptRequest 禁止访问任何其它地址，识别结束立即关闭本地服务。资源包只包含
 * 固定版本、固定校验和的白名单文件，不授予文件/系统访问权限。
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
    private suspend fun runWebViewOcr(
        context: Context,
        encoded: EncodedOcrImage,
    ): Result<Rm4LocalOcrResult> {
        val diagnostics = CopyOnWriteArrayList<String>()
        fun mark(stage: String) {
            if (diagnostics.size >= MAX_DIAGNOSTICS) runCatching { diagnostics.removeAt(0) }
            diagnostics.add(sanitizeOcrDiagnostic(stage, 140).ifBlank { "stage" })
        }

        fun diagnosticsText(): String =
            runCatching { diagnostics.joinToString(" | ").takeLast(1_000) }.getOrDefault("")

        val server = try {
            withContext(Dispatchers.IO) {
                Rm4OcrLoopbackServer(context) { relative -> mark("serve:$relative") }
            }
        } catch (t: Throwable) {
            Log.w(TAG, formatExceptionForLog("localOcr.server", t))
            val reason = sanitizeOcrDiagnostic(t.message ?: t.javaClass.simpleName, 160)
            return Result.failure(
                IllegalStateException("离线引擎启动失败（LOCAL_SERVER_INIT_FAILED @ server）：$reason")
            )
        }
        val html = buildLocalOcrHtml(encoded.dataUrl, encoded.width, encoded.height, server.origin)
        try {
            withContext(Dispatchers.IO) { server.start(html) }
        } catch (t: Throwable) {
            runCatching { server.close() }
            Log.w(TAG, formatExceptionForLog("localOcr.server.start", t))
            val reason = sanitizeOcrDiagnostic(t.message ?: t.javaClass.simpleName, 160)
            return Result.failure(
                IllegalStateException("离线引擎启动失败（LOCAL_SERVER_START_FAILED @ server）：$reason")
            )
        }

        val result = try {
            withTimeoutOrNull(OCR_TIMEOUT_MS) {
                suspendCancellableCoroutine<Result<Rm4LocalOcrResult>> { continuation ->
                    val finished = AtomicBoolean(false)
                    val mainHandler = Handler(Looper.getMainLooper())
                    val webView = WebView(context)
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
                            val parsed = parseLocalOcrPayload(payload, encoded.width, encoded.height)
                            if (parsed.isFailure) {
                                val base = parsed.exceptionOrNull()?.message ?: "离线识别失败"
                                val trace = diagnosticsText()
                                val detailed = sanitizeOcrDiagnostic(
                                    if (trace.isBlank()) base else "$base｜阶段: $trace",
                                    900,
                                )
                                Log.w(TAG, "localOcr.stage failure: $detailed")
                                finish(Result.failure(IllegalStateException(detailed)))
                            } else {
                                finish(parsed)
                            }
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
                            mark("console:${consoleMessage?.message()?.take(120)}")
                            return true
                        }
                    }
                    webView.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? {
                            val url = request.url.toString()
                            if (isAllowedOcrWebUrl(url, server.origin)) {
                                mark("allow:${url.removePrefix(server.origin).take(56)}")
                                return null
                            }
                            mark("block:${url.take(96)}")
                            return forbidRequest()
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
                                  var w = (typeof WebAssembly !== 'undefined');
                                  try { if (b) RikkaMOcr.onStage('eval:bridge=' + b + ',tess=' + t + ',fn=' + f + ',wasm=' + w); } catch (e) {}
                                  if (f) {
                                    try { window.__rm4OcrRun(); }
                                    catch (e) { try { if (b) RikkaMOcr.onStage('run-throw:' + (e && e.message ? e.message : e)); } catch (_) {} }
                                  }
                                  return 'bridge=' + b + ',tess=' + t + ',fn=' + f + ',wasm=' + w;
                                })()
                            """.trimIndent()
                            view?.evaluateJavascript(probeAndRun) { value ->
                                val probe = value.orEmpty()
                                mark("eval-result:$probe")
                                when {
                                    probe.contains("bridge=false") -> finish(
                                        Result.failure(
                                            IllegalStateException(
                                                "离线识别失败（BRIDGE_BINDING_FAILED @ bootstrap）：JS 桥接对象缺失 $probe"
                                            )
                                        )
                                    )
                                    probe.contains("fn=false") -> finish(
                                        Result.failure(
                                            IllegalStateException(
                                                "离线识别失败（PAGE_BOOTSTRAP_FAILED @ bootstrap）：页面入口未定义 $probe"
                                            )
                                        )
                                    )
                                }
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: android.webkit.WebResourceError?,
                        ) {
                            val target = request?.url?.toString()?.takeLast(72).orEmpty()
                            val description = error?.description?.toString()?.take(96).orEmpty()
                            mark("page-error:${error?.errorCode}:$target:$description")
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: WebResourceResponse?,
                        ) {
                            val target = request?.url?.toString()?.let { sanitizeOcrDiagnostic(it, 72) }.orEmpty()
                            mark("http-error:${errorResponse?.statusCode}:$target")
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?,
                        ): Boolean {
                            mark("renderer-gone:crash=${detail?.didCrash()}:priority=${detail?.rendererPriorityAtExit()}")
                            val reason = "渲染进程退出 crash=${detail?.didCrash()} priority=${detail?.rendererPriorityAtExit()}"
                            finish(
                                Result.failure(
                                    IllegalStateException(
                                        "离线识别失败（WEBVIEW_RENDERER_GONE @ webview）：$reason｜阶段: ${diagnosticsText()}"
                                    )
                                )
                            )
                            return true
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            val url = request.url.toString()
                            if (!isAllowedOcrWebUrl(url, server.origin)) {
                                mark("block-nav:${url.take(96)}")
                            }
                            return true
                        }
                    }
                    continuation.invokeOnCancellation {
                        mainHandler.post {
                            runCatching { webView.stopLoading() }
                            runCatching { webView.destroy() }
                        }
                    }
                    runCatching { webView.onResume() }
                    runCatching { webView.resumeTimers() }
                    mark("load-url")
                    webView.loadUrl("${server.origin}index.html")
                }
            }
        } finally {
            runCatching { server.close() }
        }
        return result
            ?: Result.failure<Rm4LocalOcrResult>(
                IllegalStateException(
                    "离线识别超时（TIMEOUT @ await-result）：${diagnosticsText().take(700)}"
                )
            )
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
        val json = try {
            JSONObject(payload)
        } catch (_: Throwable) {
            error(
                "离线识别结果无效（PAYLOAD_INVALID @ bridge）：" +
                    sanitizeOcrDiagnostic(payload, 160).ifBlank { "empty payload" }
            )
        }
        if (!json.optBoolean("ok", false)) {
            val code = json.optString("code", "").takeIf { OCR_ERROR_CODE.matches(it) } ?: "ENGINE_FAILED"
            val stage = json.optString("stage", "").takeIf { OCR_ERROR_STAGE.matches(it) } ?: "unknown"
            val rawReason = json.optString("message", "")
            val reason = sanitizeOcrDiagnostic(rawReason, 200).ifBlank { "未提供具体原因" }
            error("离线识别失败（$code @ $stage）：$reason")
        }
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
        localOrigin: String = DEFAULT_LOCAL_ORIGIN,
    ): String {
        val origin = localOrigin.trimEnd('/')
        val escapedData = imageDataUrl.replace("'", "\\'")
        return """
            <!doctype html>
            <html><head><meta charset="utf-8">
            <script>
            try { if (typeof RikkaMOcr !== 'undefined') RikkaMOcr.onStage('head-bridge'); } catch (e) {}
            window.__rm4OcrLastStatus = '';
            window.__rm4OcrLastLoggedStatus = '';
            window.__rm4OcrSanitize = function(value) {
              var s = String(value == null ? '' : value);
              s = s.replace(/data:[^,\s"]+,[A-Za-z0-9+/=]{16,}/gi, 'data:<redacted>');
              s = s.replace(/http:\/\/127\.0\.0\.1:\d+\/[0-9a-f]{16,}\/?/gi, 'local-pack/');
              s = s.replace(/([?&](?:token|key|api_key|sig|signature|auth|access_token)=)[^&\s"']+/gi, function(m, prefix) { return prefix + '<redacted>'; });
              s = s.replace(/[A-Za-z0-9+/=_-]{80,}/g, '<blob>');
              s = s.replace(/[\u0000-\u001f\u007f]+/g, ' ');
              s = s.replace(/\s+/g, ' ').trim();
              return s.slice(0, 220);
            };
            window.__rm4OcrFail = function(stage, code, err) {
              var msg = window.__rm4OcrSanitize(err && err.message ? err.message : err);
              try { RikkaMOcr.onStage('fail:' + stage + ':' + code + ':' + msg); } catch (_) {}
              try {
                RikkaMOcr.onResult(JSON.stringify({ ok: false, code: code, stage: stage, message: msg }));
              } catch (callbackError) {
                try { RikkaMOcr.onStage('callback-fail:' + window.__rm4OcrSanitize(callbackError && callbackError.message ? callbackError.message : callbackError)); } catch (_) {}
              }
            };
            </script>
            <script src="$origin/pack/tesseract.min.js" onerror="window.__rm4OcrScriptError='tesseract.min.js';"></script>
            </head><body><script>
            window.__rm4OcrRun = async function() {
              if (window.__rm4OcrStarted) return;
              window.__rm4OcrStarted = true;
              var currentStage = 'bootstrap';
              function stage(s) {
                currentStage = s;
                try { RikkaMOcr.onStage('stage:' + s); } catch (_) {}
              }
              try {
                stage('inline-start');
                if (typeof RikkaMOcr === 'undefined' || typeof RikkaMOcr.onResult !== 'function') return;
                if (typeof Tesseract === 'undefined' || typeof Tesseract.createWorker !== 'function') {
                  window.__rm4OcrFail('bootstrap', 'ENGINE_SCRIPT_LOAD_FAILED', window.__rm4OcrScriptError || 'Tesseract global missing');
                  return;
                }
                if (typeof WebAssembly === 'undefined' || typeof WebAssembly.validate !== 'function') {
                  window.__rm4OcrFail('feature', 'WASM_UNAVAILABLE', 'WebAssembly missing');
                  return;
                }
                var baseWasm = WebAssembly.validate(new Uint8Array([0,97,115,109,1,0,0,0,1,4,1,96,0,0,3,2,1,0,10,4,1,2,0,11]));
                var simdWasm = WebAssembly.validate(new Uint8Array([0,97,115,109,1,0,0,0,1,5,1,96,0,1,123,3,2,1,0,10,10,1,8,0,65,0,253,15,253,98,11]));
                try { RikkaMOcr.onStage('feature:wasm=' + baseWasm + ',simd=' + simdWasm); } catch (_) {}
                if (!baseWasm) {
                  window.__rm4OcrFail('feature', 'WASM_INVALID', 'WebAssembly module validation failed');
                  return;
                }
                if (!simdWasm) {
                  window.__rm4OcrFail('feature', 'WASM_SIMD_UNSUPPORTED', 'WebView WebAssembly SIMD unavailable');
                  return;
                }
                stage('create-worker');
                var worker;
                try {
                  worker = await Tesseract.createWorker('chi_sim', 1, {
                    workerPath: '$origin/pack/worker.min.js',
                    corePath: '$origin/pack/tesseract-core-simd-lstm.wasm.js',
                    langPath: '$origin/pack/tessdata',
                    gzip: true,
                    cacheMethod: 'none',
                    workerBlobURL: false,
                    logger: function(m) {
                      var status = m && m.status ? String(m.status) : 'progress';
                      window.__rm4OcrLastStatus = status;
                      if (window.__rm4OcrLastLoggedStatus !== status) {
                        window.__rm4OcrLastLoggedStatus = status;
                        try { RikkaMOcr.onStage('worker-status:' + status.slice(0, 60)); } catch (_) {}
                      }
                    }
                  });
                } catch (e) {
                  var msg = window.__rm4OcrSanitize(e && e.message ? e.message : e);
                  var last = String(window.__rm4OcrLastStatus || '');
                  var code = 'WORKER_INIT_FAILED';
                  if (/traineddata|language|Network error|Response code|fetching/i.test(msg) || /loading language/i.test(last)) {
                    code = 'LANGUAGE_LOAD_FAILED';
                  } else if (/WebAssembly|wasm|RuntimeError|compile|SIMD|memory|Aborted|TesseractCore/i.test(msg) || /initializing tesseract|loading tesseract core/i.test(last)) {
                    code = 'WASM_LOAD_FAILED';
                  } else if (/worker|importScripts|Blob|construct/i.test(msg)) {
                    code = 'WORKER_LOAD_FAILED';
                  }
                  window.__rm4OcrFail('create-worker', code, e);
                  return;
                }
                stage('recognize');
                var result;
                try {
                  result = await worker.recognize('$escapedData', {}, { blocks: true, text: true });
                } catch (e) {
                  window.__rm4OcrFail('recognize', 'RECOGNIZE_FAILED', e);
                  try { await worker.terminate(); } catch (_) {}
                  return;
                }
                stage('parse-result');
                var data = result && result.data ? result.data : null;
                if (!data) {
                  window.__rm4OcrFail('parse-result', 'RESULT_MISSING_DATA', 'recognize returned no data');
                  try { await worker.terminate(); } catch (_) {}
                  return;
                }
                var lines = [];
                if (Array.isArray(data.lines) && data.lines.length) {
                  for (var i = 0; i < data.lines.length; i++) lines.push(data.lines[i]);
                } else if (Array.isArray(data.blocks)) {
                  for (var bi = 0; bi < data.blocks.length; bi++) {
                    var block = data.blocks[bi] || {};
                    var paragraphs = block.paragraphs || [];
                    for (var pi = 0; pi < paragraphs.length; pi++) {
                      var paragraph = paragraphs[pi] || {};
                      var plines = paragraph.lines || [];
                      for (var li = 0; li < plines.length; li++) lines.push(plines[li]);
                    }
                  }
                }
                var compactLines = lines.slice(0, 300).map(function(line) {
                  var box = line && line.bbox ? line.bbox : null;
                  return {
                    text: String(line && line.text ? line.text : '').trim(),
                    confidence: Math.round(line && line.confidence ? line.confidence : 0),
                    bbox: box ? [box.x0 || 0, box.y0 || 0, box.x1 || 0, box.y1 || 0] : [0, 0, 0, 0]
                  };
                }).filter(function(line) { return line.text.length > 0; });
                var payload = JSON.stringify({
                  ok: true,
                  text: data.text || '',
                  confidence: Math.round(data.confidence || 0),
                  lines: compactLines,
                  width: $imageWidth,
                  height: $imageHeight
                });
                stage('callback');
                try {
                  RikkaMOcr.onResult(payload);
                } catch (callbackError) {
                  window.__rm4OcrFail('callback', 'CALLBACK_FAILED', callbackError);
                  try { await worker.terminate(); } catch (_) {}
                  return;
                }
                stage('done');
                try { await worker.terminate(); } catch (termError) {
                  try { RikkaMOcr.onStage('terminate-failed:' + window.__rm4OcrSanitize(termError && termError.message ? termError.message : termError)); } catch (_) {}
                }
              } catch (e) {
                window.__rm4OcrFail(currentStage, 'UNEXPECTED_JS_FAILURE', e);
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
        runCatching { stageSink(stage.orEmpty().take(140)) }
    }

    @JavascriptInterface
    fun onResult(payload: String?) {
        runCatching { resultSink(payload.orEmpty()) }
    }
}