package me.rerere.rikkahub.data.automation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

sealed class RemoteCallResult<out T> {
    data class Success<T>(val value: T) : RemoteCallResult<T>()
    data class HttpError(val code: Int, val message: String) : RemoteCallResult<Nothing>()
    data class NetworkError(val message: String) : RemoteCallResult<Nothing>()
}

/**
 * 远程节点 HTTP 客户端。只做四件事：提交（幂等 PUT）、查状态、取消、撤销凭据。
 *
 * 明确不跟随重定向：HttpURLConnection 默认会把 Authorization 一起带到 Location，
 * 恶意/配置错误的节点可以借此把 token 骗到第三方 host。这里把 3xx 当失败。
 */
class RemoteTaskClient(
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
    private val connectionFactory: (URL) -> HttpURLConnection = { url ->
        (url.openConnection() as HttpURLConnection)
    },
) {
    fun submit(baseUrl: String, token: String, request: RemoteJobRequest): RemoteCallResult<RemoteJobStatus> =
        call(
            method = "PUT",
            url = RemoteTaskProtocol.endpoint(baseUrl, "/jobs/${request.jobId}"),
            token = token,
            body = json.encodeToString(RemoteJobRequest.serializer(), request),
            idempotencyKey = request.idempotencyKey,
        ) { body -> json.decodeFromString(RemoteJobStatus.serializer(), body) }

    fun status(baseUrl: String, token: String, jobId: String): RemoteCallResult<RemoteJobStatus> =
        call(
            method = "GET",
            url = RemoteTaskProtocol.endpoint(baseUrl, "/jobs/$jobId"),
            token = token,
            body = null,
        ) { body -> json.decodeFromString(RemoteJobStatus.serializer(), body) }

    fun cancel(baseUrl: String, token: String, jobId: String): RemoteCallResult<RemoteJobStatus> =
        call(
            method = "POST",
            url = RemoteTaskProtocol.endpoint(baseUrl, "/jobs/$jobId/cancel"),
            token = token,
            body = "{}",
        ) { body -> json.decodeFromString(RemoteJobStatus.serializer(), body) }

    /** 节点侧把当前 Bearer token 标记为 revoked；本地随后删除 Keystore 密文。 */
    fun revoke(baseUrl: String, token: String, tokenId: String): RemoteCallResult<Unit> =
        call(
            method = "POST",
            url = RemoteTaskProtocol.endpoint(baseUrl, "/revoke"),
            token = token,
            body = """{"tokenId":${json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(tokenId))}}""",
        ) { Unit }

    private fun <T> call(
        method: String,
        url: String,
        token: String,
        body: String?,
        idempotencyKey: String? = null,
        parse: (String) -> T,
    ): RemoteCallResult<T> {
        var connection: HttpURLConnection? = null
        return try {
            connection = connectionFactory(URL(url))
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("User-Agent", "Rikkahub-Mate-Remote/1")
            idempotencyKey?.let { connection.setRequestProperty("Idempotency-Key", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use { readLimited(it) } ?: ""
            if (code in 300..399) {
                return RemoteCallResult.HttpError(code, "节点返回重定向，已拒绝跟随（防止凭据泄露）")
            }
            if (code !in 200..299) {
                val message = runCatching {
                    val element = json.parseToJsonElement(text)
                    element.jsonObject["error"]?.toString()?.trim('"')
                }.getOrNull() ?: text
                return RemoteCallResult.HttpError(code, RemoteTaskProtocol.redact(message).take(200))
            }
            RemoteCallResult.Success(parse(text))
        } catch (error: IOException) {
            RemoteCallResult.NetworkError(RemoteTaskProtocol.redact(error.message ?: error.javaClass.simpleName))
        } catch (error: Throwable) {
            RemoteCallResult.NetworkError("节点响应无法解析：${RemoteTaskProtocol.redact(error.message ?: "unknown")}")
        } finally {
            connection?.disconnect()
        }
    }

    private fun readLimited(input: InputStream): String {
        val buffer = ByteArray(8 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > RemoteTaskProtocol.MAX_RESPONSE_BYTES) {
                throw IOException("节点响应超过大小上限")
            }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }
}