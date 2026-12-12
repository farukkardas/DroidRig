package com.droidrig.core.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.droidrig.core.model.AuditEntry
import com.droidrig.core.model.AuditRepository
import com.droidrig.core.model.AuthMode
import com.droidrig.core.model.ChatAttachment
import com.droidrig.core.model.ChatMessageItem
import com.droidrig.core.model.ChatToolRecord
import com.droidrig.core.model.ConversationSummary
import com.droidrig.core.model.LlmRole
import com.droidrig.core.model.ModelProfile
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.RiskTier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        ModelProfileEntity::class,
        AuditLogEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun modelProfileDao(): ModelProfileDao
    abstract fun auditLogDao(): AuditLogDao
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE conversations ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
    }
}

class DataLayer(
    val conversationRepository: ConversationRepository,
    val modelProfileRepository: ModelProfileRepository,
    val auditRepository: AuditRepository,
)

object DataLayerFactory {
    fun create(context: Context, json: Json): DataLayer {
        val db = Room.databaseBuilder(context, AppDatabase::class.java, "droidrig.db")
            .addMigrations(MIGRATION_3_4)
            .fallbackToDestructiveMigration()
            .build()
        return DataLayer(
            conversationRepository = ConversationRepository(db.conversationDao(), json),
            modelProfileRepository = ModelProfileRepository(db.modelProfileDao(), json),
            auditRepository = RoomAuditRepository(db.auditLogDao()),
        )
    }
}

class ConversationRepository(
    private val dao: ConversationDao,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun observeConversations(): Flow<List<ConversationSummary>> =
        dao.observeConversations().map { list ->
            list.map { ConversationSummary(it.id, it.title, it.updatedAtMillis, it.isPinned) }
        }

    fun observeMessages(conversationId: String): Flow<List<ChatMessageItem>> =
        dao.observeMessages(conversationId).map { list ->
            list.map { entity ->
                ChatMessageItem(
                    id = entity.id,
                    conversationId = entity.conversationId,
                    role = runCatchingOrNull { LlmRole.valueOf(entity.role) } ?: LlmRole.ASSISTANT,
                    content = entity.content,
                    thinkingText = entity.thinkingText,
                    thinkingDurationMillis = entity.thinkingDurationMillis,
                    attachments = entity.attachmentsJson?.let { raw ->
                        runCatchingOrNull { json.decodeFromString<List<ChatAttachment>>(raw) }
                    }.orEmpty(),
                    toolRecord = entity.toolRecordJson?.let { raw ->
                        runCatchingOrNull { json.decodeFromString<ChatToolRecord>(raw) }
                    },
                    createdAtMillis = entity.createdAtMillis,
                )
            }
        }

    suspend fun getMostRecentConversation(): ConversationSummary? =
        dao.getMostRecentConversation()?.let { ConversationSummary(it.id, it.title, it.updatedAtMillis, it.isPinned) }

    suspend fun getMessagesSnapshot(conversationId: String): List<ChatMessageItem> =
        dao.getMessages(conversationId).map { entity ->
            ChatMessageItem(
                id = entity.id,
                conversationId = entity.conversationId,
                role = runCatchingOrNull { LlmRole.valueOf(entity.role) } ?: LlmRole.ASSISTANT,
                content = entity.content,
                thinkingText = entity.thinkingText,
                thinkingDurationMillis = entity.thinkingDurationMillis,
                attachments = entity.attachmentsJson?.let { raw ->
                    runCatchingOrNull { json.decodeFromString<List<ChatAttachment>>(raw) }
                }.orEmpty(),
                toolRecord = entity.toolRecordJson?.let { raw ->
                    runCatchingOrNull { json.decodeFromString<ChatToolRecord>(raw) }
                },
                createdAtMillis = entity.createdAtMillis,
            )
        }

    suspend fun upsertConversation(summary: ConversationSummary) {
        val inserted = dao.insertConversationIfAbsent(
            ConversationEntity(
                id = summary.id,
                title = summary.title,
                updatedAtMillis = summary.updatedAtMillis,
            )
        )
        if (inserted == -1L) {
            dao.updateConversation(
                id = summary.id,
                title = summary.title,
                updatedAtMillis = summary.updatedAtMillis,
            )
        }
    }

    suspend fun touchConversation(id: String, updatedAtMillis: Long) {
        dao.touchConversation(id, updatedAtMillis)
    }

    suspend fun setPinned(id: String, pinned: Boolean) {
        dao.setPinned(id, pinned)
    }

    suspend fun deleteMessagesFrom(conversationId: String, fromTimestampMillis: Long) {
        dao.deleteMessagesFrom(conversationId, fromTimestampMillis)
    }

    suspend fun deleteConversation(id: String) {
        dao.deleteConversation(id)
    }

    suspend fun saveMessage(item: ChatMessageItem) {
        // Store lightweight attachment metadata (avoid duplicating huge base64 blobs in SQLite)
        val storedAttachments = item.attachments.map { it.copy(base64Data = null) }
        dao.insertMessage(
            MessageEntity(
                id = item.id,
                conversationId = item.conversationId,
                role = item.role.name,
                content = item.content,
                thinkingText = item.thinkingText,
                thinkingDurationMillis = item.thinkingDurationMillis,
                attachmentsJson = storedAttachments.takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) },
                toolRecordJson = item.toolRecord?.let { json.encodeToString(it) },
                createdAtMillis = item.createdAtMillis,
            )
        )
    }
}

class ModelProfileRepository(
    private val dao: ModelProfileDao,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun observeProfiles(): Flow<List<ModelProfile>> =
        dao.observeProfiles().map { list -> list.map(::toDomain) }

    suspend fun ensureDefaultProfiles() {
        val existing = dao.getAll()
        val presets = buildList {
            if (existing.isEmpty()) {
                add(ProviderType.GEMINI)
                add(ProviderType.CLAUDE)
                add(ProviderType.OPENAI)
                add(ProviderType.CUSTOM_OPENAI)
            }
            add(ProviderType.DEEPSEEK)
            add(ProviderType.OPENROUTER)
        }
        for (type in presets) {
            val id = if (type.capabilities.customEndpoint) "default_custom" else "default_${type.name.lowercase()}"
            if (existing.none { it.id == id || it.providerType == type.name }) {
                save(ModelProfile(id, type.displayName, type, type.defaultModelId, type.defaultBaseUrl))
            }
        }
        // Fix the original preset's invalid slug without changing user-selected model IDs.
        existing.firstOrNull {
            it.id == "default_openrouter" && it.providerType == ProviderType.OPENROUTER.name &&
                it.modelId == "anthropic/claude-sonnet-5-5" && it.baseUrl == ProviderType.OPENROUTER.defaultBaseUrl
        }?.let { dao.upsert(it.copy(modelId = ProviderType.OPENROUTER.defaultModelId)) }
    }

    suspend fun save(profile: ModelProfile) {
        dao.upsert(
            ModelProfileEntity(
                id = profile.id,
                name = profile.name,
                providerType = profile.providerType.name,
                modelId = profile.modelId,
                baseUrl = profile.baseUrl,
                authMode = profile.authMode.name,
                customHeadersJson = json.encodeToString(profile.customHeaders),
            )
        )
    }

    suspend fun delete(id: String) {
        dao.delete(id)
    }

    private fun toDomain(e: ModelProfileEntity): ModelProfile = ModelProfile(
        id = e.id,
        name = e.name,
        providerType = runCatchingOrNull { ProviderType.valueOf(e.providerType) } ?: ProviderType.OPENAI,
        modelId = e.modelId,
        baseUrl = e.baseUrl,
        authMode = runCatchingOrNull { AuthMode.valueOf(e.authMode) } ?: AuthMode.API_KEY,
        customHeaders = runCatchingOrNull { json.decodeFromString<Map<String, String>>(e.customHeadersJson) }
            .orEmpty(),
    )
}

class RoomAuditRepository(
    private val dao: AuditLogDao,
) : AuditRepository {
    override suspend fun record(entry: AuditEntry) {
        dao.insert(
            AuditLogEntity(
                timestampMillis = entry.timestampMillis,
                toolName = entry.toolName,
                commandSummary = entry.commandSummary,
                riskTier = entry.riskTier.name,
                approved = entry.approved,
                exitCode = entry.exitCode,
                outputPreview = entry.outputPreview,
                durationMillis = entry.durationMillis,
            )
        )
    }

    override fun observeRecent(limit: Int): Flow<List<AuditEntry>> =
        dao.observeRecent(limit).map { list ->
            list.map { e ->
                AuditEntry(
                    id = e.id,
                    timestampMillis = e.timestampMillis,
                    toolName = e.toolName,
                    commandSummary = e.commandSummary,
                    riskTier = runCatchingOrNull { RiskTier.valueOf(e.riskTier) } ?: RiskTier.TIER_1_MUTATING,
                    approved = e.approved,
                    exitCode = e.exitCode,
                    outputPreview = e.outputPreview,
                    durationMillis = e.durationMillis,
                )
            }
        }

    override suspend fun clearAll() {
        dao.clearAll()
    }
}

private inline fun <T> runCatchingOrNull(block: () -> T): T? = try {
    block()
} catch (_: Exception) {
    null
}
