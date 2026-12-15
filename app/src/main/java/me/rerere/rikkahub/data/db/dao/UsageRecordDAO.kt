package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import me.rerere.rikkahub.data.db.entity.UsageRecordEntity

@Dao
interface UsageRecordDAO {
    @Insert
    suspend fun insert(record: UsageRecordEntity)

    @Query(
        "SELECT COALESCE(SUM(prompt_tokens), 0) AS promptTokens, " +
            "COALESCE(SUM(completion_tokens), 0) AS completionTokens, " +
            "COALESCE(SUM(cached_tokens), 0) AS cachedTokens, " +
            "COALESCE(SUM(cache_write_tokens), 0) AS cacheWriteTokens, " +
            "COALESCE(SUM(reasoning_tokens), 0) AS reasoningTokens " +
            "FROM usage_record WHERE created_at >= :since"
    )
    suspend fun getTotals(since: Long = 0): UsageTotals

    /** 自动化一次运行的实际 token 消耗；会话由 Worker 创建并独占，时间窗兜住并发写入。 */
    @Query(
        "SELECT COALESCE(SUM(prompt_tokens), 0) AS promptTokens, " +
            "COALESCE(SUM(completion_tokens), 0) AS completionTokens, " +
            "COALESCE(SUM(cached_tokens), 0) AS cachedTokens, " +
            "COALESCE(SUM(cache_write_tokens), 0) AS cacheWriteTokens, " +
            "COALESCE(SUM(reasoning_tokens), 0) AS reasoningTokens " +
            "FROM usage_record WHERE conversation_id = :conversationId " +
            "AND created_at >= :since AND created_at <= :until"
    )
    suspend fun getTotalsForConversation(conversationId: String, since: Long, until: Long): UsageTotals

    /** 按本地时间分桶汇总，[format] 是 strftime 格式，比如按天用 `%Y-%m-%d`、按月用 `%Y-%m` */
    @Query(
        "SELECT strftime(:format, created_at / 1000, 'unixepoch', 'localtime') AS bucket, " +
            "SUM(prompt_tokens) AS promptTokens, SUM(completion_tokens) AS completionTokens, " +
            "SUM(cached_tokens) AS cachedTokens, SUM(cache_write_tokens) AS cacheWriteTokens, " +
            "SUM(reasoning_tokens) AS reasoningTokens " +
            "FROM usage_record WHERE created_at >= :since GROUP BY bucket ORDER BY bucket"
    )
    suspend fun getTotalsByBucket(format: String, since: Long): List<UsageBucket>

    /** 每天（本地日期 `yyyy-MM-dd`）某类请求的次数 */
    @Query(
        "SELECT strftime('%Y-%m-%d', created_at / 1000, 'unixepoch', 'localtime') AS day, COUNT(*) AS count " +
            "FROM usage_record WHERE source = :source AND created_at >= :since GROUP BY day"
    )
    suspend fun getRequestCountPerDay(source: String, since: Long): List<DayCount>

    // 回填的旧记录可能只有 model_id 没有 model_name，按 model_id 归并，名称取任意一条非空的
    @Query(
        "SELECT model_id AS modelId, MAX(model_name) AS modelName, " +
            "SUM(prompt_tokens) AS promptTokens, SUM(completion_tokens) AS completionTokens, " +
            "SUM(cached_tokens) AS cachedTokens, SUM(cache_write_tokens) AS cacheWriteTokens, " +
            "SUM(reasoning_tokens) AS reasoningTokens " +
            "FROM usage_record WHERE created_at >= :since " +
            "GROUP BY COALESCE(model_id, model_name) " +
            "ORDER BY SUM(prompt_tokens + completion_tokens) DESC"
    )
    suspend fun getTotalsByModel(since: Long): List<ModelUsage>

    @Query(
        "SELECT source, SUM(prompt_tokens) AS promptTokens, SUM(completion_tokens) AS completionTokens, " +
            "SUM(cached_tokens) AS cachedTokens, SUM(cache_write_tokens) AS cacheWriteTokens, " +
            "SUM(reasoning_tokens) AS reasoningTokens " +
            "FROM usage_record WHERE created_at >= :since " +
            "GROUP BY source ORDER BY SUM(prompt_tokens + completion_tokens) DESC"
    )
    suspend fun getTotalsBySource(since: Long): List<SourceUsage>

    /**
     * 按项目汇总。项目来自会话固定下来的 `workspace_id`，不读助手配置——
     * 同一助手可以服务多个项目，只有会话上的值能说明这次请求实际属于哪个项目。
     * 会话已删除或从未固定项目时 workspaceId 为空，统计里归到「未归属」。
     */
    @Query(
        "SELECT c.workspace_id AS workspaceId, " +
            "SUM(u.prompt_tokens) AS promptTokens, SUM(u.completion_tokens) AS completionTokens, " +
            "SUM(u.cached_tokens) AS cachedTokens, SUM(u.cache_write_tokens) AS cacheWriteTokens, " +
            "SUM(u.reasoning_tokens) AS reasoningTokens " +
            "FROM usage_record u LEFT JOIN ConversationEntity c ON c.id = u.conversation_id " +
            "WHERE u.created_at >= :since " +
            "GROUP BY c.workspace_id " +
            "ORDER BY SUM(u.prompt_tokens + u.completion_tokens) DESC"
    )
    suspend fun getTotalsByWorkspace(since: Long): List<WorkspaceUsage>
}

data class UsageTotals(
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val cachedTokens: Long = 0,
    val cacheWriteTokens: Long = 0,
    val reasoningTokens: Long = 0,
)

data class DayCount(
    val day: String,
    val count: Int,
)

data class UsageBucket(
    val bucket: String,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val cacheWriteTokens: Long = 0,
    val reasoningTokens: Long = 0,
)

data class ModelUsage(
    val modelId: String?,
    val modelName: String?,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val cacheWriteTokens: Long = 0,
    val reasoningTokens: Long = 0,
)

data class SourceUsage(
    val source: String,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val cacheWriteTokens: Long = 0,
    val reasoningTokens: Long = 0,
)

data class WorkspaceUsage(
    /** 空表示会话已删除或从未固定项目 */
    val workspaceId: String?,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val cacheWriteTokens: Long = 0,
    val reasoningTokens: Long = 0,
)
