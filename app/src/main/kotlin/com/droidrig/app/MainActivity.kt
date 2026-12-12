package com.droidrig.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.droidrig.app.speech.OpenAiTranscriber
import com.droidrig.app.speech.SpeechInputController
import com.droidrig.app.speech.WhisperModelStore
import com.droidrig.core.model.AppDispatchers
import com.droidrig.app.speech.TextToSpeechController
import com.droidrig.app.speech.dictationLanguages
import com.droidrig.app.ui.i18n.ProvideAppStrings
import com.droidrig.app.ui.screens.ChatScreen
import com.droidrig.app.ui.components.ScreenMotion
import com.droidrig.app.ui.screens.OnboardingScreen
import com.droidrig.app.ui.screens.SettingsScreen
import com.droidrig.app.ui.screens.AgentSignInDialog
import com.droidrig.app.ui.screens.TerminalScreen
import com.droidrig.app.ui.screens.StudioScreen
import com.droidrig.app.ui.state.dictationTarget
import com.droidrig.app.ui.state.MainIntent
import com.droidrig.app.ui.state.MainViewModel
import com.droidrig.app.ui.state.RootCheckPhase
import com.droidrig.app.ui.theme.DroidRigTheme
import com.droidrig.app.studio.StudioActivityHost
import com.droidrig.app.studio.StudioLauncher
import com.droidrig.app.auth.AndroidGoogleAccountIdentity
import com.droidrig.app.auth.GoogleAuthorizationHost
import javax.inject.Inject
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay

private enum class ActiveScreen {
    SETUP,
    CHAT,
    TERMINAL,
    STUDIO,
    SETTINGS,
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var transcriber: OpenAiTranscriber
    @Inject lateinit var whisperModels: WhisperModelStore
    @Inject lateinit var dispatchers: AppDispatchers
    @Inject lateinit var googleIdentity: AndroidGoogleAccountIdentity
    @Inject lateinit var studioLauncher: StudioLauncher

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            StudioActivityHost(studioLauncher)
            GoogleAuthorizationHost(googleIdentity)
            val viewModel: MainViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val terminalState by viewModel.terminalState.collectAsStateWithLifecycle()
            val context = LocalContext.current

            val speechScope = rememberCoroutineScope()
            val speechController = remember(context, speechScope) { SpeechInputController(context, speechScope, transcriber, whisperModels, dispatchers) }
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) { speechController.interrupt() }
            fun startDictation() {
                val target = uiState.dictationTarget()
                speechController.startListening(
                    uiState.settings.dictationLanguages(),
                    uiState.settings.useWhisper,
                    uiState.settings.transcriptionKeyRef,
                ) { transcript, stoppedByUser ->
                    viewModel.onIntent(MainIntent.AppendVoiceTranscript(transcript, if (stoppedByUser) target else null))
                }
            }
            val speechState by speechController.state.collectAsStateWithLifecycle()

            LaunchedEffect(uiState.activeConversationId) {
                speechController.release()
            }

            LaunchedEffect(speechState.isFinalizing) {
                if (speechState.isFinalizing) {
                    delay(6_000L)
                    speechController.finishOnTimeout()
                }
            }

            val ttsController = remember(context) { TextToSpeechController(context) }
            val isSpeaking by ttsController.isSpeaking.collectAsStateWithLifecycle()

            LaunchedEffect(ttsController) {
                viewModel.ttsSpeakEvents.collect { reply ->
                    ttsController.speak(reply, uiState.settings.speechLocaleTag)
                }
            }

            DisposableEffect(speechController, ttsController) {
                onDispose {
                    speechController.release()
                    ttsController.release()
                }
            }

            val audioPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                if (granted) {
                    startDictation()
                }
            }

            val imagePickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia(),
            ) { uri ->
                if (uri != null) {
                    viewModel.onIntent(MainIntent.AddAttachmentUri(uri))
                }
            }

            val filePickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    viewModel.onIntent(MainIntent.AddAttachmentUri(uri))
                }
            }

            var activeScreen by rememberSaveable { mutableStateOf(ActiveScreen.CHAT) }

            DroidRigTheme(themeMode = uiState.settings.themeMode) {
                ProvideAppStrings(language = uiState.settings.appLanguage) {
                    val destination = when {
                        !uiState.settings.onboardingComplete ||
                            uiState.rootCheckPhase == RootCheckPhase.CHOOSE ||
                            uiState.rootCheckPhase == RootCheckPhase.CHECKING ||
                            uiState.rootCheckPhase == RootCheckPhase.DENIED_PROMPT -> ActiveScreen.SETUP
                        activeScreen == ActiveScreen.TERMINAL && !uiState.rootStatus.isGranted -> ActiveScreen.CHAT
                        else -> activeScreen
                    }
                    val openBrowser: (String) -> Unit = { url ->
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                    BackHandler(destination != ActiveScreen.CHAT && destination != ActiveScreen.SETUP) {
                        activeScreen = ActiveScreen.CHAT
                    }
                    ScreenMotion(destination) { screen ->
                        when (screen) {
                            ActiveScreen.SETUP -> OnboardingScreen(uiState, viewModel::onIntent, openBrowser)
                            ActiveScreen.STUDIO -> {
                                StudioScreen(
                                    onBack = { activeScreen = ActiveScreen.CHAT },
                                    onDraft = { prompt ->
                                        val draft = uiState.composerText
                                        viewModel.onIntent(MainIntent.UpdateComposer(if (draft.isBlank()) prompt else "$draft\n$prompt"))
                                        activeScreen = ActiveScreen.CHAT
                                    },
                                )
                            }
                            ActiveScreen.SETTINGS -> {
                                SettingsScreen(
                                    uiState = uiState,
                                    onIntent = viewModel::onIntent,
                                    onOpenBrowser = openBrowser,
                                    onBack = { activeScreen = ActiveScreen.CHAT },
                                )
                            }
                            ActiveScreen.TERMINAL -> {
                                TerminalScreen(
                                    terminalState = terminalState,
                                    termuxDetected = uiState.rootStatus.termuxDetected,
                                    onSendCommand = { viewModel.onIntent(MainIntent.SendTerminalCommand(it)) },
                                    onInterrupt = { viewModel.onIntent(MainIntent.InterruptTerminal) },
                                    onClear = { viewModel.onIntent(MainIntent.ClearTerminal) },
                                    onToggleTermux = { viewModel.onIntent(MainIntent.ToggleTerminalTermux(it)) },
                                    onBack = { activeScreen = ActiveScreen.CHAT },
                                )
                            }
                            ActiveScreen.CHAT -> {
                                DisposableEffect(speechController) {
                                    onDispose { speechController.interrupt() }
                                }
                                ChatScreen(
                                    uiState = uiState,
                                    speechState = speechState,
                                    isSpeaking = isSpeaking,
                                    onIntent = viewModel::onIntent,
                                    onStartMic = {
                                        val granted = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            startDictation()
                                        } else {
                                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    onStopMic = speechController::stopListening,
                                    onSpeakToggle = { text ->
                                        if (isSpeaking) ttsController.stop()
                                        else ttsController.speak(text, uiState.settings.speechLocaleTag)
                                    },
                                    onPickImage = {
                                        imagePickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    onPickFile = {
                                        filePickerLauncher.launch(arrayOf("*/*"))
                                    },
                                    onOpenStudio = { activeScreen = ActiveScreen.STUDIO },
                                    onOpenBrowser = openBrowser,
                                    onOpenTerminal = {
                                        viewModel.onIntent(MainIntent.EnsureTerminalStarted)
                                        activeScreen = ActiveScreen.TERMINAL
                                    },
                                    onOpenSettings = {
                                        viewModel.onIntent(MainIntent.RefreshSnapshots)
                                        activeScreen = ActiveScreen.SETTINGS
                                    },
                                )
                            }
                        }
                    }
                    uiState.agentSignIn?.let { page ->
                        AgentSignInDialog(page, openBrowser, viewModel::onIntent)
                    }
                }
            }
        }
    }
}
