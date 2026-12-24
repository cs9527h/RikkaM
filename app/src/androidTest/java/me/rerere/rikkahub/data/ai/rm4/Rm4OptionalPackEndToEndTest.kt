package me.rerere.rikkahub.data.ai.rm4

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.security.MessageDigest
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class Rm4OptionalPackEndToEndTest {
    private lateinit var context: Context
    private val servers = mutableListOf<LocalPackServer>()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        Rm4OptionalPackManager.deleteAll(context)
    }

    @After
    fun tearDown() = runBlocking {
        servers.forEach { runCatching { it.stop() } }
        servers.clear()
        Rm4OptionalPackManager.deleteAll(context)
    }

    @Test
    fun lifecycleInstallVerifyUpdateRollbackDeleteReinstallAndSecurity() = runBlocking {
        val rulesV1 = """{"rules":[{"pattern":"sin(?a)^2 + cos(?a)^2","replacement":"1","description":"pythagorean"}]}"""
        val serverV1 = startServer(
            "/v1/manifest.json" to manifest("symbolic-rules", 1, rulesV1, entry = "rules.json", path = "rules.json", fileUrl = "rules.json"),
            "/v1/rules.json" to rulesV1.toByteArray(),
        )
        val installedV1 = Rm4OptionalPackManager.install(context, "${serverV1.baseUrl}/v1/manifest.json")
        assertTrue(installedV1.exceptionOrNull()?.message.toString(), installedV1.isSuccess)
        val stateV1 = installedV1.getOrThrow()
        assertEquals(1, stateV1.version)
        assertTrue(stateV1.verified)
        assertTrue(Rm4OptionalPackManager.verify(context, "symbolic-rules"))
        assertTrue(Rm4OptionalPackRuntime.activeCapabilityIds().contains("arbitrary_symbolic_algebra"))
        val simplifyV1 = Rm4ScienceOperations.executeJson(
            """{"version":"1.0","operation":"symbolic_simplify","expression":"sin(x)^2 + cos(x)^2"}"""
        )
        assertEquals("\"COMPUTED\"", simplifyV1["status"].toString())
        assertTrue(simplifyV1.toString().contains("抽样"))
        assertEquals("\"1\"", simplifyV1["result"].toString())

        // 篡改已安装规则文件后深度校验失败；重载运行时不得继续宣称能力可用。
        val installedRules = File(File(context.filesDir, "rm4-optional-packs/symbolic-rules/files"), "rules.json")
        installedRules.writeText(installedRules.readText() + " ")
        assertFalse(Rm4OptionalPackManager.verify(context, "symbolic-rules"))
        Rm4OptionalPackManager.reloadRuntime(context)
        assertTrue(Rm4OptionalPackRuntime.activeCapabilityIds().isEmpty())
        assertTrue(Rm4OptionalPackManager.install(context, "${serverV1.baseUrl}/v1/manifest.json").isSuccess)

        // 更新到 v2：规则包新增结合律规则，更新后仍可验证并执行。
        val rulesV2 = """{"rules":[{"pattern":"(?a + ?b) + ?c","replacement":"?a + (?b + ?c)"}]}"""
        val serverV2 = startServer(
            "/v2/manifest.json" to manifest("symbolic-rules", 2, rulesV2, entry = "rules.json", path = "rules.json", fileUrl = "rules.json"),
            "/v2/rules.json" to rulesV2.toByteArray(),
        )
        val updated = Rm4OptionalPackManager.install(context, "${serverV2.baseUrl}/v2/manifest.json")
        assertTrue(updated.exceptionOrNull()?.message.toString(), updated.isSuccess)
        assertEquals(2, updated.getOrThrow().version)
        assertTrue(Rm4OptionalPackManager.verify(context, "symbolic-rules"))
        val simplifyV2 = Rm4ScienceOperations.executeJson(
            """{"version":"1.0","operation":"symbolic_simplify","expression":"(x + 1) + 2"}"""
        )
        assertEquals("\"COMPUTED\"", simplifyV2["status"].toString())
        assertEquals("\"x + 3\"", simplifyV2["result"].toString())

        // 更新损坏包（SHA 不匹配）必须失败并保留已安装 v2。
        val badRules = """{"rules":[{"pattern":"(?a * ?b) / ?b","replacement":"?a"}]}"""
        val serverBad = startServer(
            "/v3/manifest.json" to manifest("symbolic-rules", 3, badRules, entry = "rules.json", path = "rules.json", fileUrl = "rules.json", forcedSha = "0".repeat(64)),
            "/v3/rules.json" to badRules.toByteArray(),
        )
        val failedUpdate = Rm4OptionalPackManager.install(context, "${serverBad.baseUrl}/v3/manifest.json")
        assertTrue(failedUpdate.isFailure)
        val afterFailure = Rm4OptionalPackManager.status(context).single { it.packId == "symbolic-rules" }
        assertEquals(2, afterFailure.version)
        assertTrue(afterFailure.verified)
        assertTrue(Rm4OptionalPackRuntime.activeCapabilityIds().contains("arbitrary_symbolic_algebra"))

        // 安全拒绝：路径穿越、非 JSON 可执行文件、未知能力操作。
        val traversal = manifest("evil-pack", 1, rulesV1, entry = "../evil.json", path = "../evil.json", fileUrl = "../evil.json")
        val serverTraversal = startServer("/evil/manifest.json" to traversal, "/evil.json" to rulesV1.toByteArray())
        assertTrue(Rm4OptionalPackManager.install(context, "${serverTraversal.baseUrl}/evil/manifest.json").isFailure)
        assertFalse(File(context.filesDir, "evil.json").exists())

        val scriptPack = manifest("script-pack", 1, rulesV1, entry = "rules.js", path = "rules.js", fileUrl = "rules.js")
        val serverScript = startServer("/js/manifest.json" to scriptPack, "/js/rules.js" to "alert(1)".toByteArray())
        assertTrue(Rm4OptionalPackManager.install(context, "${serverScript.baseUrl}/js/manifest.json").isFailure)

        val badCapability = manifest(
            "cap-pack", 1, rulesV1, entry = "rules.json", path = "rules.json", fileUrl = "rules.json",
            capabilityId = "arbitrary_symbolic_algebra", operations = listOf("evaluate_real"),
        )
        val serverCap = startServer("/cap/manifest.json" to badCapability, "/cap/rules.json" to rulesV1.toByteArray())
        assertTrue(Rm4OptionalPackManager.install(context, "${serverCap.baseUrl}/cap/manifest.json").isFailure)

        // 卸载后能力立即撤回；重新安装后恢复。
        assertTrue(Rm4OptionalPackManager.delete(context, "symbolic-rules"))
        assertFalse(Rm4OptionalPackManager.verify(context, "symbolic-rules"))
        assertTrue(Rm4OptionalPackRuntime.activeCapabilityIds().isEmpty())
        val capabilities = Rm4ScienceOperations.executeJson("""{"version":"1.0","operation":"capabilities"}""")
        assertTrue(capabilities.toString().contains("not_installed"))
        assertTrue(capabilities.toString().contains("symbolic_simplify"))

        val reinstalled = Rm4OptionalPackManager.install(context, "${serverV1.baseUrl}/v1/manifest.json")
        assertTrue(reinstalled.exceptionOrNull()?.message.toString(), reinstalled.isSuccess)
        assertTrue(Rm4OptionalPackManager.verify(context, "symbolic-rules"))
        assertTrue(Rm4OptionalPackRuntime.activeCapabilityIds().contains("arbitrary_symbolic_algebra"))
        val simplifyAgain = Rm4ScienceOperations.executeJson(
            """{"version":"1.0","operation":"symbolic_simplify","expression":"sin(x)^2 + cos(x)^2"}"""
        )
        assertEquals("\"1\"", simplifyAgain["result"].toString())
    }

    private fun manifest(
        id: String,
        version: Int,
        rules: String,
        entry: String,
        path: String,
        fileUrl: String,
        forcedSha: String? = null,
        capabilityId: String = "arbitrary_symbolic_algebra",
        operations: List<String> = listOf("symbolic_simplify"),
    ): ByteArray {
        val bytes = rules.toByteArray()
        val sha = forcedSha ?: MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return JSONObject()
            .put("schemaVersion", 1)
            .put("id", id)
            .put("version", version)
            .put("title", "Symbolic Rules")
            .put("description", "Declarative rewrite rules for symbolic simplification")
            .put("entry", entry)
            .put(
                "files",
                JSONArray().put(
                    JSONObject()
                        .put("path", path)
                        .put("size", bytes.size)
                        .put("sha256", sha)
                        .put("url", fileUrl)
                )
            )
            .put(
                "capabilities",
                JSONArray().put(
                    JSONObject()
                        .put("id", capabilityId)
                        .put("title", "Symbolic Algebra")
                        .put("operations", JSONArray(operations))
                        .put("description", "Declarative AST rewrite rules")
                )
            )
            .toString().toByteArray()
    }

    private fun startServer(vararg routes: Pair<String, ByteArray>): LocalPackServer {
        val server = LocalPackServer(routes.toMap())
        server.start()
        servers += server
        return server
    }

    private class LocalPackServer(private val routes: Map<String, ByteArray>) {
        private lateinit var socket: ServerSocket
        private var worker: Thread? = null
        val baseUrl: String get() = "http://127.0.0.1:${socket.localPort}/rm4-packs"

        fun start() {
            socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
            worker = thread(isDaemon = true, name = "rm4-optional-pack-http") {
                while (!socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: SocketException) {
                        break
                    }
                    runCatching {
                        client.use { connection ->
                            val input = connection.getInputStream()
                            val requestLine = buildString {
                                while (true) {
                                    val c = input.read()
                                    if (c < 0 || c == '\n'.code) break
                                    if (c != '\r'.code) append(c.toChar())
                                }
                            }
                            while (true) {
                                var lineLength = 0
                                while (true) {
                                    val c = input.read()
                                    if (c < 0 || c == '\n'.code) break
                                    if (c != '\r'.code) lineLength++
                                }
                                if (lineLength == 0) break
                            }
                            val rawPath = requestLine.split(' ').getOrNull(1)?.substringBefore('?').orEmpty()
                            val relative = rawPath.removePrefix("/rm4-packs")
                            val payload = routes[relative]
                            val output = connection.getOutputStream()
                            if (payload == null) {
                                val body = "not found".toByteArray()
                                output.write("HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                                output.write(body)
                            } else {
                                output.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n".toByteArray())
                                output.write(payload)
                            }
                            output.flush()
                            runCatching { connection.shutdownOutput() }
                        }
                    }
                }
            }
        }

        fun stop() {
            runCatching { socket.close() }
            worker?.join(1500)
        }
    }
}
