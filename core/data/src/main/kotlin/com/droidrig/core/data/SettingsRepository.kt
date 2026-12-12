package com.droidrig.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.droidrig.core.model.ImageService
import com.droidrig.core.model.AgentMode
import com.droidrig.core.model.DeviceMode
import com.droidrig.core.model.AppLanguage
import com.droidrig.core.model.AppSettings
import com.droidrig.core.model.ApprovalPolicy
import com.droidrig.core.model.ThemeMode
import com.droidrig.core.model.ThinkingLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "droidrig_settings")

class SettingsRepository(
    private val context: Context,
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val AUTO_APPROVE_TIER_0 = booleanPreferencesKey("auto_approve_tier_0")
        val AUTO_APPROVE_TIER_1 = booleanPreferencesKey("auto_approve_tier_1")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val LAST_CONVERSATION_ID = stringPreferencesKey("last_conversation_id")
        val REPLY_LOCALE = stringPreferencesKey("reply_locale")
        val IMAGE_SERVICE = stringPreferencesKey("image_service")
        val TRANSCRIPTION_KEY_REF = stringPreferencesKey("transcription_key_ref")
        val USE_WHISPER = booleanPreferencesKey("use_whisper_small")
        val SPEECH_LOCALE = stringPreferencesKey("speech_locale")
        val AUTO_CORRECT_DICTATION = booleanPreferencesKey("auto_correct_dictation")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val THINKING_LEVEL = stringPreferencesKey("thinking_level")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val DEVICE_MODE = stringPreferencesKey("device_mode")
        val AGENT_MODE = stringPreferencesKey("agent_mode")
        val CUSTOM_INSTRUCTIONS = stringPreferencesKey("custom_instructions")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let { name ->
            ThemeMode.entries.firstOrNull { it.name == name }
        } ?: ThemeMode.DARK
        val language = prefs[Keys.APP_LANGUAGE]?.let { name ->
            AppLanguage.entries.firstOrNull { it.name == name }
        } ?: AppLanguage.SYSTEM
        val thinking = prefs[Keys.THINKING_LEVEL]?.let { name ->
            ThinkingLevel.entries.firstOrNull { it.name == name }
        } ?: ThinkingLevel.MEDIUM
        val mode = prefs[Keys.AGENT_MODE]?.let { name ->
            AgentMode.entries.firstOrNull { it.name == name }
        } ?: AgentMode.ROOT

        AppSettings(
            onboardingComplete = prefs[Keys.ONBOARDING_COMPLETE] ?: false,
            deviceMode = DeviceMode.entries.firstOrNull { it.name == prefs[Keys.DEVICE_MODE] },
            themeMode = theme,
            appLanguage = language,
            approvalPolicy = ApprovalPolicy(
                autoApproveTier0 = prefs[Keys.AUTO_APPROVE_TIER_0] ?: true,
                autoApproveTier1 = prefs[Keys.AUTO_APPROVE_TIER_1] ?: false,
            ),
            activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID],
            lastConversationId = prefs[Keys.LAST_CONVERSATION_ID],
            imageService = ImageService.entries.find { it.name == prefs[Keys.IMAGE_SERVICE] },
            transcriptionKeyRef = prefs[Keys.TRANSCRIPTION_KEY_REF],
            useWhisper = prefs[Keys.USE_WHISPER] ?: false,
            speechLocaleTag = prefs[Keys.SPEECH_LOCALE] ?: "system",
            replyLocaleTag = prefs[Keys.REPLY_LOCALE] ?: "auto",
            autoCorrectDictation = prefs[Keys.AUTO_CORRECT_DICTATION] ?: false,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: false,
            thinkingLevel = thinking,
            agentMode = mode,
            customInstructions = prefs[Keys.CUSTOM_INSTRUCTIONS] ?: "",
        )
    }

    suspend fun finishOnboarding() {
        context.settingsDataStore.edit { it[Keys.ONBOARDING_COMPLETE] = true }
    }

    suspend fun setDeviceMode(mode: DeviceMode) {
        context.settingsDataStore.edit { it[Keys.DEVICE_MODE] = mode.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setReplyLocale(tag: String) {
        context.settingsDataStore.edit { it[Keys.REPLY_LOCALE] = tag }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun setApprovalPolicy(policy: ApprovalPolicy) {
        context.settingsDataStore.edit {
            it[Keys.AUTO_APPROVE_TIER_0] = policy.autoApproveTier0
            it[Keys.AUTO_APPROVE_TIER_1] = policy.autoApproveTier1
        }
    }

    suspend fun setActiveProfileId(profileId: String) {
        context.settingsDataStore.edit { it[Keys.ACTIVE_PROFILE_ID] = profileId }
    }

    suspend fun setLastConversationId(conversationId: String?) {
        context.settingsDataStore.edit { prefs ->
            if (conversationId == null) prefs.remove(Keys.LAST_CONVERSATION_ID)
            else prefs[Keys.LAST_CONVERSATION_ID] = conversationId
        }
    }

    suspend fun setUseWhisper(enabled: Boolean) {
        context.settingsDataStore.edit {
            it[Keys.USE_WHISPER] = enabled
            if (enabled) it.remove(Keys.TRANSCRIPTION_KEY_REF)
        }
    }

    suspend fun selectPaidTranscription(keyRef: String?) {
        context.settingsDataStore.edit {
            if (keyRef == null) it.remove(Keys.TRANSCRIPTION_KEY_REF)
            else {
                it[Keys.TRANSCRIPTION_KEY_REF] = keyRef
                it[Keys.USE_WHISPER] = false
            }
        }
    }

    suspend fun setSpeechLocale(localeTag: String) {
        context.settingsDataStore.edit { it[Keys.SPEECH_LOCALE] = localeTag }
    }

    suspend fun setAutoCorrectDictation(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_CORRECT_DICTATION] = enabled }
    }

    suspend fun setImageService(service: ImageService?) {
        context.settingsDataStore.edit { prefs ->
            if (service == null) prefs.remove(Keys.IMAGE_SERVICE)
            else prefs[Keys.IMAGE_SERVICE] = service.name
        }
    }

    suspend fun setTtsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.TTS_ENABLED] = enabled }
    }

    suspend fun setThinkingLevel(level: ThinkingLevel) {
        context.settingsDataStore.edit { it[Keys.THINKING_LEVEL] = level.name }
    }

    suspend fun setAgentMode(mode: AgentMode) {
        context.settingsDataStore.edit { it[Keys.AGENT_MODE] = mode.name }
    }

    suspend fun setCustomInstructions(text: String) {
        context.settingsDataStore.edit { it[Keys.CUSTOM_INSTRUCTIONS] = text }
    }
}
