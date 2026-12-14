package me.rerere.rikkahub.data.db.dao

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.db.entity.UsageRecordEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class UsageRecordDAOTest {
    private lateinit var database: AppDatabase
    private lateinit var dao: UsageRecordDAO

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java,
        ).openHelperFactory(RequerySQLiteOpenHelperFactory()).build()
        dao = database.usageRecordDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun requestsAreCountedPerLocalDayForTheSourceSinceTheStart() = runBlocking {
        insert("2026-08-11T23:00:00", "CHAT")
        insert("2026-08-12T00:30:00", "CHAT")
        insert("2026-08-12T23:59:00", "CHAT")
        insert("2026-08-12T12:00:00", "TITLE")
        insert("2026-08-13T08:00:00", "CHAT")

        val counts = dao.getRequestCountPerDay("CHAT", epochMillis("2026-08-12T00:00:00"))

        assertEquals(mapOf("2026-08-12" to 2, "2026-08-13" to 1), counts.associate { it.day to it.count })
    }

    private suspend fun insert(localDateTime: String, source: String) {
        dao.insert(
            UsageRecordEntity(
                createdAt = epochMillis(localDateTime),
                source = source,
                providerId = null,
                modelId = null,
                modelName = null,
                assistantId = null,
                conversationId = null,
                promptTokens = 10,
                completionTokens = 1,
                cachedTokens = 0,
            )
        )
    }

    private fun epochMillis(localDateTime: String): Long =
        LocalDateTime.parse(localDateTime).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun workspaceTotalsFollowConversationOwnershipAndDeletedConversationsBecomeUnassigned() = runBlocking {
        val conversationDao = database.conversationDao()
        conversationDao.insert(conversation("c-project", "w-project"))
        conversationDao.insert(conversation("c-loose", ""))
        conversationDao.insert(conversation("c-deleted", "w-deleted"))

        insertUsage("c-project", prompt = 100, completion = 20)
        insertUsage("c-loose", prompt = 30, completion = 5)
        insertUsage("c-deleted", prompt = 70, completion = 7)
        dao.insert(
            UsageRecordEntity(
                createdAt = epochMillis("2026-12-13T10:00:00"),
                source = "CHAT",
                providerId = null,
                modelId = null,
                modelName = null,
                assistantId = null,
                conversationId = null,
                promptTokens = 9,
                completionTokens = 1,
                cachedTokens = 0,
            )
        )

        val beforeDelete = dao.getTotalsByWorkspace(epochMillis("2026-12-01T00:00:00"))
        assertEquals(listOf("w-project", "w-deleted", "", null), beforeDelete.map { it.workspaceId })
        assertEquals(100L, beforeDelete.single { it.workspaceId == "w-project" }.promptTokens)
        assertEquals(20L, beforeDelete.single { it.workspaceId == "w-project" }.completionTokens)
        assertEquals(9L, beforeDelete.single { it.workspaceId == null }.promptTokens)

        conversationDao.deleteById("c-deleted")

        val afterDelete = dao.getTotalsByWorkspace(epochMillis("2026-12-01T00:00:00"))
        assertEquals(listOf("w-project", null, ""), afterDelete.map { it.workspaceId })
        // 删除会话后历史用量仍在，但项目归属未知，归入「未归属」，不能凭空消失
        assertEquals(79L, afterDelete.single { it.workspaceId == null }.promptTokens)
    }

    private suspend fun insertUsage(conversationId: String, prompt: Int, completion: Int) {
        dao.insert(
            UsageRecordEntity(
                createdAt = epochMillis("2026-12-13T12:00:00"),
                source = "CHAT",
                providerId = null,
                modelId = null,
                modelName = null,
                assistantId = null,
                conversationId = conversationId,
                promptTokens = prompt,
                completionTokens = completion,
                cachedTokens = 0,
            )
        )
    }

    private fun conversation(id: String, workspaceId: String) = ConversationEntity(
        id = id,
        assistantId = "a",
        title = id,
        nodes = "[]",
        createAt = 0,
        updateAt = 0,
        chatSuggestions = "[]",
        isPinned = false,
        workspaceId = workspaceId,
    )

}
