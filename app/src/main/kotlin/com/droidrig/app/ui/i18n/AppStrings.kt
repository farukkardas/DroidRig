package com.droidrig.app.ui.i18n

import android.content.res.Configuration
import android.content.res.Resources
import com.droidrig.core.agent.acp.AcpIssue
import android.text.TextUtils
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.droidrig.app.R
import com.droidrig.core.model.AppLanguage
import com.droidrig.core.model.RiskTier
import java.text.NumberFormat
import java.util.Locale

@Immutable
class AppStrings(private val resources: Resources, val locale: Locale) {
    val modelSearch = resources.getString(R.string.ui_model_search)
    val reasoning = resources.getString(R.string.ui_reasoning)
    val noMatch = resources.getString(R.string.ui_no_match)
    val signOut = resources.getString(R.string.ui_sign_out)
    val refreshModels = resources.getString(R.string.ui_refresh_models)
    val chatOnly = resources.getString(R.string.ui_chat_only)
    val configure = resources.getString(R.string.ui_configure)
    val publicCatalog = resources.getString(R.string.ui_public_catalog)
    fun agentMessage(issue: AcpIssue) = resources.getString(issue.messageResource())
    val defaultAccess = resources.getString(R.string.ui_default_access)
    val rootedAccess = resources.getString(R.string.ui_rooted_access)
    val plan = resources.getString(R.string.ui_plan)
    val accessTitle = resources.getString(R.string.ui_access_title)
    val accessHint = resources.getString(R.string.ui_access_hint)
    val chooseAccess = resources.getString(R.string.ui_choose_access)
    val checkingRoot = resources.getString(R.string.ui_checking_root)
    val rootUnavailable = resources.getString(R.string.ui_root_unavailable)
    val approvalRequired = resources.getString(R.string.ui_approval_required)
    val readOnly = resources.getString(R.string.ui_read_only)
    val mutating = resources.getString(R.string.ui_mutating)
    val destructive = resources.getString(R.string.ui_destructive)
    val tokens = resources.getString(R.string.ui_tokens)
    val yes = resources.getString(R.string.ui_yes)
    val no = resources.getString(R.string.ui_no)
    val active = resources.getString(R.string.ui_active)
    val paidVoiceHint = resources.getString(
        R.string.ui_paid_voice_hint,
        NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 4 }.format(0.0045),
    )
    val usingVoiceKey = resources.getString(R.string.ui_using_voice_key)
    val usingProviderKey = resources.getString(R.string.ui_using_provider_key)
    val switchToAndroid = resources.getString(R.string.ui_switch_to_android)
    val useProviderKey = resources.getString(R.string.ui_use_provider_key)
    val openaiKey = resources.getString(R.string.ui_openai_key)
    val enablePaidVoice = resources.getString(R.string.ui_enable_paid_voice)
    val useSavedKey = resources.getString(R.string.ui_use_saved_key)
    val addVoiceKey = resources.getString(R.string.ui_add_voice_key)
    val removeVoiceKey = resources.getString(R.string.ui_remove_voice_key)
    val readingFile = resources.getString(R.string.ui_reading_file)
    val attachmentFailed = resources.getString(R.string.ui_attachment_failed)
    val excelFailed = resources.getString(R.string.ui_excel_failed)
    val excelTooLarge = resources.getString(R.string.ui_excel_too_large)
    val partialFile = resources.getString(R.string.ui_partial_file)
    val fileSaved = resources.getString(R.string.ui_file_saved)
    val fileFailed = resources.getString(R.string.ui_file_failed)
    val imageTools = resources.getString(R.string.ui_image_tools)
    val imageHelp = resources.getString(R.string.ui_image_help)
    val localDrawing = resources.getString(R.string.ui_local_drawing)
    val forgetImageKey = resources.getString(R.string.ui_forget_image_key)
    val imageConsent = resources.getString(R.string.ui_image_consent)
    val light = resources.getString(R.string.ui_light)
    val dark = resources.getString(R.string.ui_dark)
    val accounts = resources.getString(R.string.ui_accounts)
    val profiles = resources.getString(R.string.ui_profiles)
    val apiKey = resources.getString(R.string.ui_api_key)
    val optionalKey = resources.getString(R.string.ui_optional_key)
    val editProfile = resources.getString(R.string.ui_edit_profile)
    val profileName = resources.getString(R.string.ui_profile_name)
    val modelId = resources.getString(R.string.ui_model_id)
    val clearKey = resources.getString(R.string.ui_clear_key)
    val keepKey = resources.getString(R.string.ui_keep_key)
    val replaceKey = resources.getString(R.string.ui_replace_key)
    val saved = resources.getString(R.string.ui_saved)
    val add = resources.getString(R.string.ui_add)
    val agentMode = resources.getString(R.string.ui_agent_mode)
    val readOnlyHint = resources.getString(R.string.ui_read_only_hint)
    val rootStatus = resources.getString(R.string.ui_root_status)
    val policy = resources.getString(R.string.ui_policy)
    val selectModel = resources.getString(R.string.ui_select_model)
    val attach = resources.getString(R.string.ui_attach)
    val toBottom = resources.getString(R.string.ui_to_bottom)
    val deny = resources.getString(R.string.ui_deny)
    val allowSession = resources.getString(R.string.ui_allow_session)
    val allowOnce = resources.getString(R.string.ui_allow_once)
    val sessions = resources.getString(R.string.ui_sessions)
    val newSession = resources.getString(R.string.ui_new_session)
    val searchSessions = resources.getString(R.string.ui_search_sessions)
    val noSessionsYet = resources.getString(R.string.ui_no_sessions_yet)
    val noMatchingSessions = resources.getString(R.string.ui_no_matching_sessions)
    val settings = resources.getString(R.string.ui_settings)
    val terminal = resources.getString(R.string.ui_terminal)
    val backToChat = resources.getString(R.string.ui_back_to_chat)
    val askPlaceholderRoot = resources.getString(R.string.ui_ask_placeholder_root)
    val askPlaceholderLimited = resources.getString(R.string.ui_ask_placeholder_limited)
    val emptyHeroTitle = resources.getString(R.string.ui_empty_hero_title)
    val attachImage = resources.getString(R.string.ui_attach_image)
    val attachFile = resources.getString(R.string.ui_attach_file)
    val voiceInput = resources.getString(R.string.ui_voice_input)
    val listeningNow = resources.getString(R.string.ui_listening_now)
    val send = resources.getString(R.string.ui_send)
    val stop = resources.getString(R.string.ui_stop)
    val retry = resources.getString(R.string.ui_retry)
    val edit = resources.getString(R.string.ui_edit)
    val copy = resources.getString(R.string.ui_copy)
    val speak = resources.getString(R.string.ui_speak)
    val stopSpeaking = resources.getString(R.string.ui_stop_speaking)
    val pin = resources.getString(R.string.ui_pin)
    val unpin = resources.getString(R.string.ui_unpin)
    val rename = resources.getString(R.string.ui_rename)
    val delete = resources.getString(R.string.ui_delete)
    val oauthSignIn = resources.getString(R.string.ui_oauth_sign_in)
    val nextStep = resources.getString(R.string.ui_next_step)
    val connectProvider = resources.getString(R.string.ui_connect_provider)
    val skipSetup = resources.getString(R.string.ui_skip_setup)
    val customProvider = resources.getString(R.string.ui_custom_provider)
    val connected = resources.getString(R.string.ui_connected)
    val waitingForBrowser = resources.getString(R.string.ui_waiting_for_browser)
    val defaultHint = resources.getString(R.string.ui_default_hint)
    val rootedHint = resources.getString(R.string.ui_rooted_hint)
    val changeLater = resources.getString(R.string.ui_change_later)
    val googleAccount = resources.getString(R.string.ui_google_account)
    val retryGoogle = resources.getString(R.string.ui_retry_google)
    val signingIn = resources.getString(R.string.ui_signing_in)
    val googleIncomplete = resources.getString(R.string.ui_google_incomplete)
    val googleRegistration = resources.getString(R.string.ui_google_registration)
    val cancel = resources.getString(R.string.ui_cancel)
    val save = resources.getString(R.string.ui_save)
    val providersTab = resources.getString(R.string.ui_providers_tab)
    val agentTab = resources.getString(R.string.ui_agent_tab)
    val rootSafetyTab = resources.getString(R.string.ui_root_safety_tab)
    val appearanceTab = resources.getString(R.string.ui_appearance_tab)
    val voiceTab = resources.getString(R.string.ui_voice_tab)
    val auditTab = resources.getString(R.string.ui_audit_tab)
    val customInstructionsTitle = resources.getString(R.string.ui_custom_instructions_title)
    val customInstructionsSubtitle = resources.getString(R.string.ui_custom_instructions_subtitle)
    val customInstructionsPlaceholder = resources.getString(R.string.ui_custom_instructions_placeholder)
    val appLanguageTitle = resources.getString(R.string.ui_app_language_title)
    val autoSpeakTitle = resources.getString(R.string.ui_auto_speak_title)
    val autoSpeakSubtitle = resources.getString(R.string.ui_auto_speak_subtitle)
    val snapshotsTitle = resources.getString(R.string.ui_snapshots_title)
    val snapshotsEmpty = resources.getString(R.string.ui_snapshots_empty)
    val restore = resources.getString(R.string.ui_restore)
    val planModeHint = resources.getString(R.string.ui_plan_mode_hint)
    val rootModeHint = resources.getString(R.string.ui_root_mode_hint)
    val systemLanguage = resources.getString(R.string.ui_system_language)
    val searchLanguage = resources.getString(R.string.ui_search_language)
    val speechLanguage = resources.getString(R.string.ui_speech_language)
    val replyLanguage = resources.getString(R.string.ui_reply_language)
    val automatic = resources.getString(R.string.ui_automatic)
    val themeTitle = resources.getString(R.string.ui_theme_title)
    val dictation = resources.getString(R.string.ui_dictation)
    val autoCorrect = resources.getString(R.string.ui_auto_correct)
    val stopDictation = resources.getString(R.string.ui_stop_dictation)
    val apkTitle = resources.getString(R.string.ui_apk_title)
    val apkPick = resources.getString(R.string.ui_apk_pick)
    val apkCompare = resources.getString(R.string.ui_apk_compare)
    val apkDraft = resources.getString(R.string.ui_apk_draft)
    val apkLocal = resources.getString(R.string.ui_apk_local)
    val apkNoBase = resources.getString(R.string.ui_apk_no_base)
    val apkInstalled = resources.getString(R.string.ui_apk_installed)
    val apkPrevious = resources.getString(R.string.ui_apk_previous)
    val apkVersion = resources.getString(R.string.ui_apk_version)
    val apkDevice = resources.getString(R.string.ui_apk_device)
    val apkNeedsSdk = resources.getString(R.string.ui_apk_needs_sdk)
    val apkWrongAbi = resources.getString(R.string.ui_apk_wrong_abi)
    val apkOlder = resources.getString(R.string.ui_apk_older)
    val apkSigner = resources.getString(R.string.ui_apk_signer)
    val apkSame = resources.getString(R.string.ui_apk_same)
    val apkRotated = resources.getString(R.string.ui_apk_rotated)
    val apkDifferent = resources.getString(R.string.ui_apk_different)
    val apkUnknown = resources.getString(R.string.ui_apk_unknown)
    val apkRequested = resources.getString(R.string.ui_apk_requested)
    val apkAdded = resources.getString(R.string.ui_apk_added)
    val apkRemoved = resources.getString(R.string.ui_apk_removed)
    val apkBadFile = resources.getString(R.string.ui_apk_bad_file)
    val apkBadPackage = resources.getString(R.string.ui_apk_bad_package)
    val apkLimit = resources.getString(R.string.ui_apk_limit)
    val apkNote = resources.getString(R.string.ui_apk_note)
    val speechHint = resources.getString(R.string.ui_speech_hint)
    val replyHint = resources.getString(R.string.ui_reply_hint)
    val costHint = resources.getString(R.string.ui_cost_hint)

    fun riskLabel(tier: RiskTier): String = when (tier) {
        RiskTier.TIER_0_READ_ONLY -> readOnly
        RiskTier.TIER_1_MUTATING -> mutating
        RiskTier.TIER_2_DESTRUCTIVE -> destructive
    }
}

val LocalAppStrings = staticCompositionLocalOf<AppStrings> { error("App strings are not available") }

internal fun AcpIssue.messageResource(): Int = when (this) {
    AcpIssue.STARTUP -> R.string.ui_acp_startup
    AcpIssue.BROWSER -> R.string.ui_acp_browser
    AcpIssue.SIGN_IN -> R.string.ui_retry_google
    AcpIssue.UNAVAILABLE -> R.string.ui_acp_unavailable
    AcpIssue.NO_MODELS -> R.string.ui_acp_no_models
    AcpIssue.MODEL_CHANGED -> R.string.ui_acp_model_changed
    AcpIssue.INCOMPLETE -> R.string.ui_acp_incomplete
}

@Composable
fun ProvideAppStrings(language: AppLanguage, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val systemLocale = configuration.locales[0]
    val locale = if (language == AppLanguage.SYSTEM || language.tag == systemLocale.language) {
        systemLocale
    } else Locale.forLanguageTag(language.tag)
    val strings = remember(context, configuration, language) {
        val config = Configuration(configuration)
        if (language != AppLanguage.SYSTEM) config.setLocale(locale)
        AppStrings(context.createConfigurationContext(config).resources, locale)
    }
    val direction = if (TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL) {
        LayoutDirection.Rtl
    } else LayoutDirection.Ltr
    CompositionLocalProvider(LocalAppStrings provides strings, LocalLayoutDirection provides direction) {
        content()
    }
}
