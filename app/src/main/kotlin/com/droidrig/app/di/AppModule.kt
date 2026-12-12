package com.droidrig.app.di

import android.content.Context
import com.droidrig.app.BuildConfig
import com.droidrig.app.artifacts.ImageApi
import com.droidrig.app.artifacts.ArtifactFiles
import com.droidrig.app.artifacts.IllustrationTool
import com.droidrig.core.tools.CreateDocumentTool
import com.droidrig.app.media.AttachmentReader
import com.droidrig.app.speech.OpenAiTranscriber
import com.droidrig.core.agent.AgentEngine
import com.droidrig.core.agent.ContextCompactor
import com.droidrig.core.agent.DictationCorrector
import com.droidrig.core.agent.OutputTruncator
import com.droidrig.core.agent.ProviderResolver
import com.droidrig.core.agent.RiskClassifier
import com.droidrig.core.agent.SecretRedactor
import com.droidrig.core.agent.SystemPromptBuilder
import com.droidrig.core.agent.ToolExecutionPipeline
import com.droidrig.core.agent.ToolResolver
import com.droidrig.core.auth.ClaudeOAuthClient
import com.droidrig.core.auth.GoogleGeminiOAuthClient
import com.droidrig.app.auth.AndroidGoogleAccountIdentity
import com.droidrig.core.auth.OAuthAccountManager
import com.droidrig.core.auth.OpenAiOAuthClient
import com.droidrig.core.data.ConversationRepository
import com.droidrig.core.data.DataLayer
import com.droidrig.core.data.DataLayerFactory
import com.droidrig.core.data.KeystoreSecretStore
import com.droidrig.core.data.ModelProfileRepository
import com.droidrig.core.data.SettingsRepository
import com.droidrig.core.llm.AnthropicProvider
import com.droidrig.core.llm.GeminiProvider
import com.droidrig.core.llm.KtorWebFetcher
import com.droidrig.core.llm.ModelsDevCatalogService
import com.droidrig.core.llm.OpenAiCompatibleProvider
import com.droidrig.core.llm.ProviderRegistry
import com.droidrig.core.model.AgentTool
import com.droidrig.core.model.AppClock
import com.droidrig.core.model.AppDispatchers
import com.droidrig.core.model.RootAccess
import com.droidrig.core.model.AuditRepository
import com.droidrig.core.model.FileOperator
import com.droidrig.core.model.LlmProvider
import com.droidrig.core.model.ModelCatalogService
import com.droidrig.core.model.ProviderType
import com.droidrig.core.model.ScreenCapturer
import com.droidrig.core.model.SecretStore
import com.droidrig.core.model.ShellExecutor
import com.droidrig.core.model.SnapshotManager
import com.droidrig.core.model.WebFetcher
import com.droidrig.core.root.InteractiveRootTerminal
import com.droidrig.core.root.LibsuFileOperator
import com.droidrig.core.root.LibsuScreenCapturer
import com.droidrig.core.root.LibsuShellExecutor
import com.droidrig.core.root.LibsuSnapshotManager
import com.droidrig.app.device.DeviceStatusTool
import com.droidrig.app.studio.AndroidStudioWorkspace
import com.droidrig.core.tools.AppStudioTool
import com.droidrig.core.tools.AndroidSystemTool
import com.droidrig.core.tools.DeviceScreenTool
import com.droidrig.core.tools.FileOpsTool
import com.droidrig.core.tools.ShellExecTool
import com.droidrig.core.tools.ToolRegistry
import com.droidrig.core.tools.WebFetchTool
import com.droidrig.core.tools.WebSearchTool
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.UserAgent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDispatchers(): AppDispatchers = object : AppDispatchers {
        override val main: CoroutineDispatcher = Dispatchers.Main
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
    }

    @Provides
    @Singleton
    fun provideClock(): AppClock = object : AppClock {
        override fun nowEpochMillis(): Long = System.currentTimeMillis()
    }

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideHttpClient(): HttpClient = HttpClient(OkHttp) {
        install(UserAgent) { agent = "DroidRig/${BuildConfig.VERSION_NAME} (Android)" }
        engine {
            config {
                connectTimeout(30, TimeUnit.SECONDS)
                readTimeout(0, TimeUnit.SECONDS) // streaming SSE
                writeTimeout(60, TimeUnit.SECONDS)
            }
        }
    }

    @Provides
    @Singleton
    fun provideImageApi(json: Json) = ImageApi(singleRequestClient(), json)

    @Provides
    @Singleton
    fun provideTranscriber(secrets: SecretStore, json: Json) = OpenAiTranscriber(singleRequestClient(), secrets, json)

    private fun singleRequestClient() = HttpClient(OkHttp) {
        followRedirects = false
        engine {
            config {
                retryOnConnectionFailure(false)
                followRedirects(false)
                followSslRedirects(false)
                connectTimeout(20, TimeUnit.SECONDS)
                readTimeout(180, TimeUnit.SECONDS)
                writeTimeout(60, TimeUnit.SECONDS)
            }
        }
    }

    @Provides
    @Singleton
    fun provideDataLayer(@ApplicationContext context: Context, json: Json): DataLayer =
        DataLayerFactory.create(context, json)

    @Provides
    @Singleton
    fun provideConversationRepository(dataLayer: DataLayer): ConversationRepository =
        dataLayer.conversationRepository

    @Provides
    @Singleton
    fun provideModelProfileRepository(dataLayer: DataLayer): ModelProfileRepository =
        dataLayer.modelProfileRepository

    @Provides
    @Singleton
    fun provideAuditRepository(dataLayer: DataLayer): AuditRepository =
        dataLayer.auditRepository

    @Provides
    @Singleton
    fun provideSettingsRepository(@ApplicationContext context: Context): SettingsRepository =
        SettingsRepository(context)

    @Provides
    @Singleton
    fun provideAttachmentReader(
        @ApplicationContext context: Context,
        dispatchers: AppDispatchers,
    ): AttachmentReader = AttachmentReader(context, dispatchers)

    @Provides
    @Singleton
    fun provideSecretStore(
        @ApplicationContext context: Context,
        dispatchers: AppDispatchers,
    ): SecretStore = KeystoreSecretStore(context, dispatchers)

    @Provides
    @Singleton
    fun provideRootAccess() = RootAccess()

    @Provides
    @Singleton
    fun provideShellExecutor(
        access: RootAccess,
        dispatchers: AppDispatchers,
        clock: AppClock,
    ): ShellExecutor = LibsuShellExecutor(dispatchers, clock, access)

    @Provides
    @Singleton
    fun provideFileOperator(
        access: RootAccess,
        @ApplicationContext context: Context,
        shellExecutor: ShellExecutor,
        dispatchers: AppDispatchers,
        clock: AppClock,
    ): FileOperator = LibsuFileOperator(context, shellExecutor, dispatchers, clock, access)

    @Provides
    @Singleton
    fun provideProviderRegistry(httpClient: HttpClient, json: Json): ProviderRegistry =
        ProviderRegistry(
            listOf(
                OpenAiCompatibleProvider(httpClient, json),
                AnthropicProvider(httpClient, json),
                GeminiProvider(httpClient, json),
            )
        )

    @Provides
    @Singleton
    fun provideModelCatalogService(httpClient: HttpClient, json: Json): ModelCatalogService =
        ModelsDevCatalogService(httpClient, json)

    @Provides
    @Singleton
    fun provideOAuthAccountManager(
        secretStore: SecretStore,
        httpClient: HttpClient,
        dispatchers: AppDispatchers,
        clock: AppClock,
        json: Json,
        googleIdentity: AndroidGoogleAccountIdentity,
    ): OAuthAccountManager = OAuthAccountManager(
        secretStore = secretStore,
        googleIdentity = googleIdentity,
        geminiClient = GoogleGeminiOAuthClient(httpClient, clock, json),
        openAiClient = OpenAiOAuthClient(httpClient, dispatchers, clock, json),
        claudeClient = ClaudeOAuthClient(httpClient, clock, json),
        clock = clock,
        json = json,
    )

    @Provides
    @Singleton
    fun provideWebFetcher(httpClient: HttpClient): WebFetcher = KtorWebFetcher(httpClient)

    @Provides
    @Singleton
    fun provideScreenCapturer(
        @ApplicationContext context: Context,
        shellExecutor: ShellExecutor,
        dispatchers: AppDispatchers,
    ): ScreenCapturer = LibsuScreenCapturer(context.cacheDir, shellExecutor, dispatchers)

    @Provides
    @Singleton
    fun provideSnapshotManager(
        shellExecutor: ShellExecutor,
        dispatchers: AppDispatchers,
    ): SnapshotManager = LibsuSnapshotManager(shellExecutor, dispatchers)

    @Provides
    @Singleton
    fun provideInteractiveRootTerminal(dispatchers: AppDispatchers, access: RootAccess): InteractiveRootTerminal =
        InteractiveRootTerminal(dispatchers, access)

    @Provides
    @Singleton
    fun provideContextCompactor(): ContextCompactor = ContextCompactor()

    @Provides
    @Singleton
    fun provideToolRegistry(
        status: DeviceStatusTool,
        files: ArtifactFiles,
        illustration: IllustrationTool,
        studio: AndroidStudioWorkspace,
        shellExecutor: ShellExecutor,
        fileOperator: FileOperator,
        webFetcher: WebFetcher,
        screenCapturer: ScreenCapturer,
        json: Json,
    ): ToolRegistry = ToolRegistry(
        listOf(
            status,
            CreateDocumentTool(files, json),
            illustration,
            AppStudioTool(studio, json),
            ShellExecTool(shellExecutor, json),
            FileOpsTool(fileOperator, json),
            AndroidSystemTool(shellExecutor, json),
            DeviceScreenTool(screenCapturer, json),
            WebSearchTool(webFetcher, json),
            WebFetchTool(webFetcher, json),
        )
    )

    @Provides
    @Singleton
    fun provideRiskClassifier(): RiskClassifier = RiskClassifier()

    @Provides
    @Singleton
    fun provideSecretRedactor(): SecretRedactor = SecretRedactor()

    @Provides
    @Singleton
    fun provideOutputTruncator(): OutputTruncator = OutputTruncator()

    @Provides
    @Singleton
    fun provideToolExecutionPipeline(
        riskClassifier: RiskClassifier,
        secretRedactor: SecretRedactor,
        outputTruncator: OutputTruncator,
        secretStore: SecretStore,
        auditRepository: AuditRepository,
        clock: AppClock,
    ): ToolExecutionPipeline = ToolExecutionPipeline(
        riskClassifier = riskClassifier,
        secretRedactor = secretRedactor,
        outputTruncator = outputTruncator,
        secretStore = secretStore,
        auditRepository = auditRepository,
        clock = clock,
    )

    @Provides
    @Singleton
    fun provideProviderResolver(registry: ProviderRegistry): ProviderResolver = object : ProviderResolver {
        override fun resolve(type: ProviderType): LlmProvider = registry.resolve(type)
    }

    @Provides
    @Singleton
    fun provideDictationCorrector(
        resolver: ProviderResolver,
        redactor: SecretRedactor,
        secretStore: SecretStore,
    ) = DictationCorrector(resolver, redactor, secretStore)

    @Provides
    @Singleton
    fun provideAgentEngine(
        providerResolver: ProviderResolver,
        toolRegistry: ToolRegistry,
        pipeline: ToolExecutionPipeline,
    ): AgentEngine = AgentEngine(
        providerResolver = providerResolver,
        toolResolver = object : ToolResolver {
            override fun allTools(): List<AgentTool> = toolRegistry.allTools()
            override fun find(name: String): AgentTool? = toolRegistry.find(name)
        },
        pipeline = pipeline,
        promptBuilder = SystemPromptBuilder(),
    )
}
