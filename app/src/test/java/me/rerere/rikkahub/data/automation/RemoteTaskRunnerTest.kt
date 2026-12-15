package me.rerere.rikkahub.data.automation

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.dao.AutomationTaskDAO
import me.rerere.rikkahub.data.db.entity.AutomationTaskEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files

class RemoteTaskRunnerTest {
    private class FakeDao : AutomationTaskDAO {
        val rows = MutableStateFlow<Map<String, AutomationTaskEntity>>(emptyMap())
        override fun observeAll(): Flow<List<AutomationTaskEntity>> = MutableStateFlow(rows.value.values.toList())
        override suspend fun getById(id: String): AutomationTaskEntity? = rows.value[id]
        override suspend fun insert(task: AutomationTaskEntity) { rows.value = rows.value + (task.id to task) }
        override suspend fun update(task: AutomationTaskEntity) { rows.value = rows.value + (task.id to task) }
        override suspend fun listBySource(source: String): List<AutomationTaskEntity> =
            rows.value.values.filter { it.source == source }
        override suspend fun delete(id: String) { rows.value = rows.value - id }
    }

    private class FakeVault : RemoteTokenStore {
        val values = mutableMapOf<String, String>()
        override fun put(nodeId: String, token: String) { values[nodeId] = token }
        override fun get(nodeId: String): String? = values[nodeId]
        override fun delete(nodeId: String) { values.remove(nodeId) }
        override fun has(nodeId: String): Boolean = values.containsKey(nodeId)
    }

    private lateinit var server: HttpServer
    private lateinit var dao: FakeDao
    private lateinit var repository: AutomationTaskRepository
    private lateinit var store: RemoteNodeStore
    private lateinit var runner: RemoteTaskRunner
    private lateinit var task: AutomationTask
    private lateinit var node: RemoteNodeConfig
    private var jobState = "QUEUED"
    private var jobResult: String? = null
    private var jobError: String? = null
    private var statusCode = 200
    private var cancelCalls = 0

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/jobs/") { exchange ->
            val path = exchange.requestURI.path
            if (path.endsWith("/cancel")) {
                cancelCalls++
                jobState = "CANCELLED"
                respond(exchange, 200, statusJson())
                return@createContext
            }
            if (exchange.requestMethod == "PUT") {
                jobState = "QUEUED"
                respond(exchange, 200, statusJson())
            } else {
                respond(exchange, statusCode, statusJson())
            }
        }
        server.start()

        dao = FakeDao()
        repository = AutomationTaskRepository(dao)
        val root = Files.createTempDirectory("remote-runner").toFile()
        store = RemoteNodeStore(root, FakeVault())
        node = store.addNode("node", "http://127.0.0.1:${server.address.port}", "0123456789abcdef")
        runner = RemoteTaskRunner(
            repository = repository,
            store = store,
            client = RemoteTaskClient(),
            history = AutomationRunHistory(root),
        )
        task = AutomationTask(
            id = "task-1",
            title = "报告",
            prompt = "写报告",
            assistantId = "00000000-0000-0000-0000-000000000001",
            scheduleType = AutomationScheduleType.ONE_TIME,
            nextRunAt = 1,
            intervalMinutes = null,
            zoneId = "Asia/Shanghai",
            status = AutomationTaskStatus.SCHEDULED,
            enabled = true,
            source = SOURCE_USER,
            conversationId = null,
            lastRunAt = null,
            lastResult = null,
            lastError = null,
            createdAt = 1,
            updatedAt = 1,
        )
        runBlocking { dao.insert(task.toEntity()) }
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun statusJson(): String = buildString {
        append("""{"jobId":"job","state":"$jobState","progress":50,"updatedAt":1""")
        jobResult?.let { append(""","result":${quote(it)}""") }
        jobError?.let { append(""","error":${quote(it)}""") }
        append("}")
    }

    private fun quote(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun respond(exchange: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    @Test
    fun submitsThenPollsUntilSuccessAndClearsBinding() = runBlocking {
        val binding = store.bind(task.id, node.id, deadlineAt = Long.MAX_VALUE)
        val first = runner.poll(task, binding, AutomationReportConfig())
        assertTrue(first is RemoteRunOutcome.PollLater)
        assertEquals("QUEUED", store.binding(task.id)!!.lastState)

        jobState = "RUNNING"
        val second = runner.poll(task, store.binding(task.id)!!, AutomationReportConfig())
        assertTrue(second is RemoteRunOutcome.PollLater)

        jobState = "SUCCEEDED"
        jobResult = "报告正文"
        val third = runner.poll(task, store.binding(task.id)!!, AutomationReportConfig())
        assertTrue(third is RemoteRunOutcome.Finished)
        assertTrue((third as RemoteRunOutcome.Finished).success)
        assertEquals("报告正文", dao.rows.value["task-1"]!!.lastResult)
        assertEquals("SUCCEEDED", dao.rows.value["task-1"]!!.status)
        assertNull(store.binding(task.id))
    }

    @Test
    fun authFailureStopsWithoutRetry() = runBlocking {
        val binding = store.bind(task.id, node.id, deadlineAt = Long.MAX_VALUE)
        statusCode = 401
        val outcome = runner.poll(task, binding, AutomationReportConfig())
        assertTrue(outcome is RemoteRunOutcome.Finished)
        assertFalse((outcome as RemoteRunOutcome.Finished).success)
        assertEquals("FAILED", dao.rows.value["task-1"]!!.status)
        assertNull(store.binding(task.id))
    }

    @Test
    fun deadlineCancelsRemoteJobAndFailsLocally() = runBlocking {
        val binding = store.bind(task.id, node.id, deadlineAt = System.currentTimeMillis() - 1)
        val outcome = runner.poll(task, binding, AutomationReportConfig())
        assertTrue(outcome is RemoteRunOutcome.Finished)
        assertEquals(1, cancelCalls)
        assertEquals("FAILED", dao.rows.value["task-1"]!!.status)
    }
}