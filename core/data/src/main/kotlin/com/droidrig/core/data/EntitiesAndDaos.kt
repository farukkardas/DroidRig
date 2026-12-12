package com.droidrig.core.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val updatedAtMillis: Long,
    val isPinned: Boolean = false,
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("conversationId")],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val content: String,
    val thinkingText: String? = null,
    val thinkingDurationMillis: Long = 0L,
    val attachmentsJson: String? = null,
    val toolRecordJson: String?,
    val createdAtMillis: Long,
)

@Entity(tableName = "model_profiles")
data class ModelProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val providerType: String,
    val modelId: String,
    val baseUrl: String,
    val authMode: String,
    val customHeadersJson: String,
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long,
    val toolName: String,
    val commandSummary: String,
    val riskTier: String,
    val approved: Boolean,
    val exitCode: Int?,
    val outputPreview: String,
    val durationMillis: Long,
)

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, updatedAtMillis DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getMostRecentConversation(): ConversationEntity?

    // IMPORTANT: Never use OnConflictStrategy.REPLACE on parent table with CASCADE child FK!
    // SQLite REPLACE does DELETE+INSERT which wipes all child messages via ON DELETE CASCADE.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConversationIfAbsent(entity: ConversationEntity): Long

    @Query("UPDATE conversations SET title = :title, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun updateConversation(id: String, title: String, updatedAtMillis: Long)

    @Query("UPDATE conversations SET updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun touchConversation(id: String, updatedAtMillis: Long)

    @Query("UPDATE conversations SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAtMillis ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAtMillis ASC")
    suspend fun getMessages(conversationId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(entity: MessageEntity)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND createdAtMillis >= :fromTimestampMillis")
    suspend fun deleteMessagesFrom(conversationId: String, fromTimestampMillis: Long)
}

@Dao
interface ModelProfileDao {
    @Query("SELECT * FROM model_profiles ORDER BY name ASC")
    fun observeProfiles(): Flow<List<ModelProfileEntity>>

    @Query("SELECT * FROM model_profiles")
    suspend fun getAll(): List<ModelProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ModelProfileEntity)

    @Query("DELETE FROM model_profiles WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface AuditLogDao {
    @Insert
    suspend fun insert(entity: AuditLogEntity)

    @Query("SELECT * FROM audit_logs ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AuditLogEntity>>

    @Query("DELETE FROM audit_logs")
    suspend fun clearAll()
}
