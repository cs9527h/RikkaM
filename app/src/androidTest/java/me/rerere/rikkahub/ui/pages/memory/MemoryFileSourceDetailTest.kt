package me.rerere.rikkahub.ui.pages.memory

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.viewModelScope
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.ui.testutil.describeSemanticsTrees
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.HistoryMemoryCandidate
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.MemoryHistorySource
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class MemoryFileSourceDetailTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = "synthetic-memory-library"
    private val source = MemoryHistorySource(Uuid.random(), Uuid.random(), "2026-02-03T04:05:06Z", "synthetic-job")
    private val retained = "  Synthetic retained phrase.  \nPunctuation: [#7]!"
    private val loadRequests = mutableListOf<MemoryHistorySource>()
    private val opened = mutableListOf<String>()
    private lateinit var db: AppDatabase
    private lateinit var vm: MemoryFileVM

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .openHelperFactory(RequerySQLiteOpenHelperFactory())
            .build()
        vm = MemoryFileVM(
            memoryId = scope,
            path = null,
            memoryRepository = MemoryRepository(db.memoryDao()),
            historyMemoryDao = db.historyMemoryDao(),
        )
    }

    @After
    fun tearDown() {
        if (::vm.isInitialized) vm.viewModelScope.cancel()
        if (::db.isInitialized) db.close()
    }

    private fun candidate(
        key: String,
        evidence: String,
        anchor: MemoryHistorySource = source,
    ) = HistoryMemoryCandidate(
        jobId = checkNotNull(anchor.jobId),
        key = key,
        scope = scope,
        category = "topics",
        subject = "Synthetic subject",
        fact = "Synthetic summary, not the original excerpt.",
        evidence = evidence,
        conversationId = anchor.conversationId.toString(),
        messageId = anchor.messageId.toString(),
        sourceTime = anchor.time,
        status = "saved",
    )

    private fun insert(vararg candidates: HistoryMemoryCandidate) = runBlocking {
        db.historyMemoryDao().addCandidates(candidates.toList())
    }

    private fun show(vararg sources: MemoryHistorySource) {
        val file = MemoryFile(
            path = "/topics/synthetic.md",
            updatedAt = 0L,
            content = buildString {
                appendLine("Synthetic summary, not the original excerpt.")
                for (anchor in sources) {
                    appendLine("<!-- history-source ${anchor.conversationId} ${anchor.messageId} ${anchor.time} ${anchor.jobId} -->")
                }
            },
        )
        compose.setContent {
            val settings = remember { Settings() }
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalSettings provides settings) {
                    MemoryFileDetail(
                        innerPadding = PaddingValues(),
                        file = file,
                        onToggleOutdated = {},
                        onConfirmValid = {},
                        openSource = { opened += it },
                        loadExcerpt = {
                            loadRequests += it
                            vm.sourceExcerpt(it)
                        },
                    )
                }
            }
        }
    }

    private fun openSource() {
        val timestamp = source.time.replace('T', ' ')
        compose.onNodeWithText(timestamp).assertIsDisplayed().performClick()
    }

    private fun waitForText(text: String) {
        try {
            compose.waitUntil(timeoutMillis = 20_000) {
                compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (timeout: ComposeTimeoutException) {
            // 超时把当前语义树带出来：区分"还在加载"、"显示了不可用提示"与"组件根本没渲染"。
            // 语义树可能被 CI 截断，先把结论性的三态标记放在消息最前面。
            val loading = context.getString(R.string.memory_source_loading).let {
                compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty()
            }
            val unavailable = context.getString(R.string.memory_source_unavailable).let {
                compose.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty()
            }
            throw AssertionError(
                "等待文本超时: $text\nloading=$loading unavailable=$unavailable loadRequests=$loadRequests\n" +
                    "可见语义树:\n" + compose.describeSemanticsTrees(),
                timeout,
            )
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun chosenTimestampOpensExactRetainedExcerptAndCorrectConversation() {
        val other = source.copy(
            conversationId = Uuid.random(),
            messageId = Uuid.random(),
            time = "2026-02-02T01:02:03Z",
            jobId = "different-job",
        )
        val otherText = "Different synthetic conversation"
        insert(candidate("matching", retained), candidate("other", otherText, other))
        show(source, other)

        openSource()
        waitForText(retained)
        compose.onNodeWithText(otherText).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(source), loadRequests)
            assertTrue(opened.isEmpty())
        }

        compose.onNodeWithText(context.getString(R.string.memory_source_open_chat)).performClick()
        compose.runOnIdle { assertEquals(listOf(source.conversationId.toString()), opened) }
    }

    /**
     * 弹窗内容来自 DAO：先证明查询本身能在真实 Room 上取回带首尾空格、换行与标点的原始证据，
     * 这样 UI 断言失败时可以直接区分“查询没取到”与“弹窗没渲染”。
     */
    @Test
    fun retainedExcerptQueryReturnsExactEvidence() = runBlocking {
        // 一条事实：原句必须逐字返回，含首尾空格、换行与标点。
        insert(candidate("matching", retained))
        assertEquals(retained, vm.sourceExcerpt(source))
        // 同一条消息里重复保存同一段证据（DISTINCT 后仍是一条）也照常返回。
        insert(candidate("duplicate", retained))
        assertEquals(retained, vm.sourceExcerpt(source))
        // 同一消息出现两段不同证据时不猜，宁可显示“不可用”。
        insert(candidate("other", "Different synthetic conversation"))
        assertEquals(null, vm.sourceExcerpt(source))
        assertEquals(null, vm.sourceExcerpt(source.copy(jobId = "missing-job")))
    }

    @Test
    fun missingExactSourceDoesNotSubstituteDifferentTimestampScopeOrPendingExcerpt() {
        val decoys = listOf("Wrong timestamp excerpt", "Other library excerpt", "Pending excerpt")
        insert(
            candidate("date", decoys[0], source.copy(time = "2026-02-03T04:05:07Z")),
            candidate("scope", decoys[1]).copy(scope = "another-synthetic-library"),
            candidate("pending", decoys[2]).copy(status = "pending"),
        )
        show(source)

        openSource()
        waitForText(context.getString(R.string.memory_source_unavailable))
        decoys.forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.runOnIdle {
            assertEquals(listOf(source), loadRequests)
            assertTrue(opened.isEmpty())
        }
    }

    @Test
    fun multipleDistinctSavedExcerptsAppearUnavailableWithoutGuessing() {
        val first = "First distinct synthetic excerpt"
        val second = "Second distinct synthetic excerpt"
        insert(candidate("one", first), candidate("two", second))
        show(source)

        openSource()
        waitForText(context.getString(R.string.memory_source_unavailable))
        compose.onNodeWithText(first).assertDoesNotExist()
        compose.onNodeWithText(second).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(source), loadRequests)
            assertTrue(opened.isEmpty())
        }
    }
}
