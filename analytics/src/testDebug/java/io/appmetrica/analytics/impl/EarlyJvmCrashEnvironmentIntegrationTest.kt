package io.appmetrica.analytics.impl

import android.annotation.SuppressLint
import android.content.Context
import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.coreapi.internal.clientcomponents.ClientComponentsInitializer
import io.appmetrica.analytics.coreapi.internal.executors.IHandlerExecutor
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.client.ProcessConfiguration
import io.appmetrica.analytics.impl.clientcomponents.ClientComponentsInitializerProvider
import io.appmetrica.analytics.impl.crash.UnhandledExceptionEventFormer
import io.appmetrica.analytics.impl.crash.jvm.client.AllThreads
import io.appmetrica.analytics.impl.crash.jvm.client.AppMetricaUncaughtExceptionHandler
import io.appmetrica.analytics.impl.crash.utils.ThreadsStateDumper
import io.appmetrica.analytics.impl.proxy.AppMetricaFacadeProvider
import io.appmetrica.analytics.impl.proxy.AppMetricaProxy
import io.appmetrica.analytics.impl.proxy.synchronous.SynchronousStageExecutor
import io.appmetrica.analytics.impl.utils.executors.ClientExecutorProvider
import io.appmetrica.analytics.impl.utils.limitation.SimpleMapLimitation
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger
import io.appmetrica.analytics.logger.common.BaseReleaseLogger
import io.appmetrica.analytics.testutils.ClientServiceLocatorRule
import io.appmetrica.gradle.androidtestutils.rules.ContextRule
import io.appmetrica.gradle.androidtestutils.rules.LogRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.on
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.staticRule
import org.assertj.core.api.Assertions.assertThat
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@SuppressLint("RobolectricUsage") // Android context and process state in crash report creation
@RunWith(RobolectricTestRunner::class)
internal class EarlyJvmCrashEnvironmentIntegrationTest : CommonTest() {

    private val apiKey = UUID.randomUUID().toString()
    private val logger: PublicLogger = mock()

    @get:Rule
    val contextRule = ContextRule()

    @get:Rule
    val logRule = LogRule()

    @get:Rule
    val clientServiceLocatorRule = ClientServiceLocatorRule()

    @get:Rule
    val appMetricaFacadeRule = staticRule<AppMetricaFacade>()

    @get:Rule
    val baseReleaseLoggerRule = staticRule<BaseReleaseLogger>()

    @get:Rule
    val loggerStorageRule = staticRule<LoggerStorage> {
        on { LoggerStorage.getOrCreatePublicLogger(anyOrNull()) } doReturn logger
        on { LoggerStorage.getMainPublicOrAnonymousLogger() } doReturn logger
    }

    @get:Rule
    val extraMetaInfoRetrieverRule = constructionRule<ExtraMetaInfoRetriever>()

    @get:Rule
    val threadsStateDumperRule = constructionRule<ThreadsStateDumper> {
        on { getThreadsDumpForCrash(any()) } doReturn emptyList()
        on { threadsDumpForAnr } doReturn AllThreads("test")
    }

    private val initializer: ClientComponentsInitializer = mock()

    @get:Rule
    val initializerProviderRule = constructionRule<ClientComponentsInitializerProvider> {
        on { getClientComponentsInitializer() } doReturn initializer
    }

    private val activationExecutor: IHandlerExecutor = mock()
    private val coreExecutor: IHandlerExecutor = mock { on { handler } doReturn mock() }
    private val coreExecutorProvider: ClientExecutorProvider = mock {
        on { defaultExecutor } doReturn coreExecutor
    }
    private val facade: AppMetricaFacade = mock()
    private val facadeProvider: AppMetricaFacadeProvider = mock()
    private val reportsSender: ReportsSender = mock()

    @Test
    fun `jvm crash contains configuration environment before full activation`() {
        val report = reportCrashBeforeFullActivation()

        assertThat(report.isCrashReport).isTrue()
        assertThat(report.report.eventEnvironment).isEqualTo("""{"screen":"startup"}""")
    }

    @Test
    fun `jvm crash sees an environment key from a repeated activation before full activation`() {
        val context = contextRule.context
        val report = reportCrashBeforeFullActivation {
            whenever(AppMetricaFacade.isFullyInitialized()).thenReturn(true)
            activate(
                context,
                AppMetricaConfig.newConfigBuilder(apiKey)
                    .withSessionsAutoTrackingEnabled(false)
                    .withErrorEnvironmentValue("build", "next")
                    .build()
            )
        }

        val environment = JSONObject(requireNotNull(report.report.eventEnvironment))
        assertThat(environment.getString("screen")).isEqualTo("startup")
        assertThat(environment.getString("build")).isEqualTo("next")
    }

    @Test
    fun `jvm crash sees a put while the activation queue is paused`() {
        val report = reportCrashBeforeFullActivation {
            putErrorEnvironmentValue("screen", "current")
        }

        assertThat(report.report.eventEnvironment).isEqualTo("""{"screen":"current"}""")
    }

    @Test
    fun `jvm crash ignores a put with an empty key`() {
        val report = reportCrashBeforeFullActivation {
            putErrorEnvironmentValue("", "ignored")
        }

        assertThat(report.report.eventEnvironment).isEqualTo("""{"screen":"startup"}""")
    }

    @Test
    fun `jvm crash sees a removal while the activation queue is paused`() {
        val report = reportCrashBeforeFullActivation {
            putErrorEnvironmentValue("screen", null)
        }

        assertThat(report.report.eventEnvironment).isNull()
    }

    @Test
    fun `jvm crash sees a clear while the activation queue is paused`() {
        val report = reportCrashBeforeFullActivation {
            clearErrorEnvironment()
        }

        assertThat(report.report.eventEnvironment).isNull()
    }

    @Test
    fun `queued report error uses the environment when the report is formed`() {
        val report = reportAfterEnvironmentUpdate(
            report = { reportError("queued error", IllegalStateException("test")) },
            update = { putErrorEnvironmentValue("screen", "after") },
        )

        assertThat(report.type).isEqualTo(InternalEvents.EVENT_TYPE_EXCEPTION_USER_PROTOBUF.typeId)
        assertThat(report.eventEnvironment).isEqualTo("""{"screen":"after"}""")
    }

    @Test
    fun `queued ANR uses the cleared environment when the report is formed`() {
        val report = reportAfterEnvironmentUpdate(
            report = { reportAnr(emptyMap()) },
            update = { clearErrorEnvironment() },
        )

        assertThat(report.type).isEqualTo(InternalEvents.EVENT_TYPE_ANR.typeId)
        assertThat(report.eventEnvironment).isNull()
    }

    private fun reportAfterEnvironmentUpdate(
        report: AppMetricaProxy.() -> Unit,
        update: AppMetricaProxy.() -> Unit,
    ): CoreClientEvent {
        val context = contextRule.context
        val proxy = createProxy(context)
        val reportsHandler: ReportsHandler = mock()
        val mainReporter = MainReporter(
            MainReporterComponents(context, facade, ProcessConfiguration(context, null), reportsHandler, mock())
        )
        val mainReporterProvider: MainReporterApiConsumerProvider = mock()
        whenever(facadeProvider.peekInitializedImpl()).thenReturn(facade)
        whenever(facade.mainReporterApiConsumerProvider).thenReturn(mainReporterProvider)
        doReturn(mainReporter).whenever(mainReporterProvider).mainReporter

        proxy.putErrorEnvironmentValue("screen", "before")
        clearInvocations(activationExecutor)
        proxy.report()
        val task = argumentCaptor<Runnable>()
        verify(activationExecutor).post(task.capture())

        proxy.update()
        task.firstValue.run()

        val event = argumentCaptor<CoreClientEvent>()
        verify(reportsHandler).reportEvent(event.capture(), any())
        return event.firstValue
    }

    private fun reportCrashBeforeFullActivation(
        update: AppMetricaProxy.() -> Unit = {},
    ): ReportToSend {
        val context = contextRule.context
        val proxy = createProxy(context)
        val config = AppMetricaConfig.newConfigBuilder(apiKey)
            .withCrashReporting(true)
            .withAppOpenTrackingEnabled(false)
            .withSessionsAutoTrackingEnabled(false)
            .withErrorEnvironmentValue("screen", "startup")
            .build()

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(null)
        try {
            proxy.activate(context, config)

            verify(activationExecutor).post(any<Runnable>())
            proxy.update()
            verify(facade, never()).activateFull(any<AppMetricaConfig>())
            Thread.getDefaultUncaughtExceptionHandler().uncaughtException(
                Thread.currentThread(),
                IllegalStateException("startup")
            )

            val sent = argumentCaptor<ReportToSend>()
            verify(reportsSender).sendCrash(sent.capture())
            return sent.firstValue
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
            AppMetricaUncaughtExceptionHandler.reset()
        }
    }

    private fun createProxy(context: Context): AppMetricaProxy {
        doAnswer {
            throw AssertionError("Crash handler failed", it.getArgument<Throwable>(0))
        }.whenever(logger).error(any<Throwable>(), anyOrNull())
        val reportsHandler = ReportsHandler(
            mock(),
            UnhandledExceptionEventFormer(),
            mock(),
            mock(),
            reportsSender
        )
        whenever(clientServiceLocatorRule.instance.errorEnvironment)
            .thenReturn(ErrorEnvironment(SimpleMapLimitation(logger, ErrorEnvironment.TAG)))
        val reporterFactory = ReporterFactory(
            context,
            ProcessConfiguration(context, null),
            reportsHandler,
            mock(),
            mock()
        )
        val core = AppMetricaCore(context, coreExecutorProvider)
        whenever(clientServiceLocatorRule.clientExecutorProvider.defaultExecutor).thenReturn(activationExecutor)
        whenever(clientServiceLocatorRule.processNameProvider.getProcessName()).thenReturn("test")
        whenever(context.applicationContext).thenReturn(context)
        whenever(facadeProvider.getInitializedImpl(context)).thenReturn(facade)
        whenever(facade.reporterFactory).thenReturn(reporterFactory)
        doAnswer {
            core.activate(it.getArgument<AppMetricaConfig>(0), facade)
        }.whenever(facade).activateCore(any<AppMetricaConfig>())
        val webViewHandler: WebViewJsInterfaceHandler = mock()
        return AppMetricaProxy(
            facadeProvider,
            mock(),
            mock(),
            webViewHandler,
            SynchronousStageExecutor(facadeProvider, webViewHandler),
            mock(),
            mock(),
            clientServiceLocatorRule.sessionsTrackingManager
        )
    }
}
