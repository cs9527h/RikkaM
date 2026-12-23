package me.rerere.rikkahub.data.ai.rm4.ocr

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.SecureRandom

/**
 * 仅绑定 127.0.0.1 的临时 HTTP 资源服务，供离线 OCR WebView 页面与 Worker 同源加载资源包。
 *
 * Android WebView 的 shouldInterceptRequest 不会可靠拦截 Web Worker 发起的脚本/语言模型请求；
 * 真实 Tesseract Worker 因此会走系统网络栈并因无法解析 appassets 域名而失败。这里改为：
 * - 只监听回环地址，不访问外部网络，也不接受外部连接；
 * - 使用 128 位随机路径前缀，只提供 index.html 和 [Rm4OcrPackSpec.files] 白名单文件；
 * - 返回正确的 MIME、Content-Length，禁止缓存与目录穿越；
 * - 识别结束后由调用方立即关闭，不留下常驻服务。
 */
internal class Rm4OcrLoopbackServer(
    context: Context,
    private val requestSink: (String) -> Unit = {},
) : Closeable {
    private val appContext = context.applicationContext
    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
    private val prefix = "/$nonce/"
    val origin: String = "http://127.0.0.1:${serverSocket.localPort}$prefix"

    @Volatile
    private var htmlBytes: ByteArray? = null
    @Volatile
    private var running = false
    private var acceptThread: Thread? = null

    fun start(html: String) {
        check(!running) { "server already started" }
        htmlBytes = html.toByteArray(Charsets.UTF_8)
        running = true
        acceptThread = Thread({ acceptLoop() }, "rm4-ocr-loopback").apply {
            isDaemon = true
            start()
        }
    }

    private fun acceptLoop() {
        runCatching { serverSocket.soTimeout = 400 }
        while (running) {
            val client = try {
                serverSocket.accept()
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: SocketException) {
                break
            } catch (_: IOException) {
                break
            }
            Thread({ handle(client) }, "rm4-ocr-loopback-conn").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 5_000
            val input = BufferedInputStream(client.getInputStream())
            val requestLine = readLine(input, MAX_REQUEST_LINE) ?: return
            var consumed = requestLine.length
            while (true) {
                val line = readLine(input, MAX_HEADER_LINE) ?: return
                consumed += line.length
                if (consumed > MAX_HEADERS_BYTES) {
                    writeError(client, 431, "Headers Too Large")
                    return
                }
                if (line.isEmpty()) break
            }
            val parts = requestLine.split(' ')
            if (parts.size < 2) {
                writeError(client, 400, "Bad Request")
                return
            }
            val method = parts[0]
            if (method != "GET" && method != "HEAD") {
                writeError(client, 405, "Method Not Allowed")
                return
            }
            val rawPath = parts[1].substringBefore('?').substringBefore('#')
            if (!rawPath.startsWith(prefix) || rawPath.contains("..")) {
                writeError(client, 404, "Not Found")
                return
            }
            val relative = rawPath.removePrefix(prefix)
            when {
                relative == "index.html" -> {
                    val body = htmlBytes ?: ByteArray(0)
                    requestSink("index.html")
                    writeResponse(client, method, "text/html; charset=utf-8", body.size.toLong(), null, body)
                }

                relative.startsWith("pack/") -> {
                    val packPath = relative.removePrefix("pack/")
                    val spec = Rm4OcrPackSpec.files.firstOrNull { it.path == packPath }
                    val file = if (spec == null) null else Rm4OcrPackManager.packFile(appContext, packPath)
                    if (spec == null || file == null || !file.isFile || file.length() != spec.size) {
                        requestSink("miss:$packPath")
                        writeError(client, 404, "Not Found")
                        return
                    }
                    requestSink(packPath)
                    writeResponse(client, method, spec.mime, file.length(), file)
                }

                else -> {
                    requestSink("miss:$relative")
                    writeError(client, 404, "Not Found")
                }
            }
        } catch (_: IOException) {
            // 连接被 WebView 中止或服务关闭时忽略，不能影响识别主流程。
        } finally {
            runCatching { client.close() }
        }
    }

    private fun writeResponse(
        client: Socket,
        method: String,
        mime: String,
        length: Long,
        body: File?,
        bodyBytes: ByteArray? = null,
    ) {
        val out = BufferedOutputStream(client.getOutputStream())
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ").append(mime).append("\r\n")
            append("Content-Length: ").append(length).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        if (method == "GET") {
            if (bodyBytes != null) {
                out.write(bodyBytes)
            } else if (body != null) {
                body.inputStream().use { input -> input.copyTo(out) }
            }
        }
        out.flush()
    }

    private fun writeError(client: Socket, status: Int, reason: String) {
        val phrase = when (status) {
            400 -> "Bad Request"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            431 -> "Request Header Fields Too Large"
            else -> "Forbidden"
        }
        val body = reason.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status $phrase\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Connection: close\r\n\r\n"
        BufferedOutputStream(client.getOutputStream()).also { out ->
            out.write(headers.toByteArray(Charsets.US_ASCII))
            out.write(body)
            out.flush()
        }
    }

    private fun readLine(input: BufferedInputStream, limit: Int): String? {
        val buffer = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (buffer.isEmpty()) null else buffer.toString()
            if (c == '\n'.code) return buffer.toString().trimEnd('\r')
            if (buffer.length >= limit) return null
            buffer.append(c.toChar())
        }
    }

    override fun close() {
        running = false
        runCatching { serverSocket.close() }
        acceptThread?.let { thread ->
            runCatching { thread.join(1_000) }
        }
        acceptThread = null
    }

    private companion object {
        const val MAX_REQUEST_LINE = 2_048
        const val MAX_HEADER_LINE = 4_096
        const val MAX_HEADERS_BYTES = 32_768
    }
}