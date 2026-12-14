package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.data.db.entity.AutomationTaskEntity

@Dao
interface AutomationTaskDAO {
    @Query("SELECT * FROM automation_task ORDER BY enabled DESC, next_run_at ASC, created_at DESC")
    fun observeAll(): Flow<List<AutomationTaskEntity>>

    @Query("SELECT * FROM automation_task WHERE id = :id")
    suspend fun getById(id: String): AutomationTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: AutomationTaskEntity)

    @Update
    suspend fun update(task: AutomationTaskEntity)

    @Query("SELECT * FROM automation_task WHERE source = :source")
    suspend fun listBySource(source: String): List<AutomationTaskEntity>

    @Query("DELETE FROM automation_task WHERE id = :id")
    suspend fun delete(id: String)

}
