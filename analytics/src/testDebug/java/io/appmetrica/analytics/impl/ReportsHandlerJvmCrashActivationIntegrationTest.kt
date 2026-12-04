package io.appmetrica.analytics.impl

import android.annotation.SuppressLint
import android.content.ContentValues
import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.coreapi.internal.executors.IHandlerExecutor
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.client.ProcessConfiguration
import io.appmetrica.analytics.impl.crash.UnhandledExceptionEventFormer
import io.appmetrica.analytics.impl.crash.jvm.client.AllThreads
import io.appmetrica.analytics.impl.crash.jvm.client.AppMetricaUncaughtExceptionHandler
import io.appmetrica.analytics.impl.crash.jvm.client.ICrashProcessor
import io.appmetrica.analytics.impl.crash.jvm.client.ThreadUncaughtExceptionHandlerInstaller
import io.appmetrica.analytics.impl.modules.client.ClientModulesInitializer
import io.appmetrica.analytics.impl.proxy.AppMetricaFacadeProvider
import io.appmetrica.analytics.impl.proxy.AppMetricaProxy
import io.appmetrica.analytics.impl.referrer.client.ReferrerHelper
import io.appmetrica.analytics.impl.selfreporting.AppMetricaSelfReportFacade
import io.appmetrica.analytics.impl.startup.StartupHelper
import io.appmetrica.analytics.internal.CounterConfigurationReporterType
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger
import io.appmetrica.analytics.testutils.ClientServiceLocatorRule
import io.appmetrica.gradle.androidtestutils.rules.ContextRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.on
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.staticRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner

@SuppressLint("RobolectricUsage") // Crash reports snapshot their configuration through Android ContentValues.
@RunWith(RobolectricTestRunner::class)
internal class ReportsHandlerJvmCrashActivationIntegrationTest : CommonTest() {

    private val sharedErrorEnvironment: ErrorEnvironment = mock {
        on { toJsonString() } doReturn "{}"
    }

    @get:Rule
    val contextRule = ContextRule()
    private val context by contextRule

    @get:Rule
    val clientServiceLocatorRule = ClientServiceLocatorRule()

    @get:Rule
    val mainReporterComponentsRule = constructionRule<MainReporterComponents> {
        on { errorEnvironment } doReturn sharedErrorEnvironment
    }

    @get:Rule
    val mainReporterRule = constructionRule<MainReporter>()

    private val logger: PublicLogger = mock()

    @get:Rule
    val loggerStorageRule = staticRule<LoggerStorage> {
        on { LoggerStorage.getOrCreateMainPublicLogger(any()) } doReturn logger
        on { LoggerStorage.getOrCreatePublicLogger(anyOrNull()) } doReturn logger
        on { LoggerStorage.getMainPublicOrAnonymousLogger() } doReturn logger
    }

    @get:Rule
    val extraMetaInfoRetrieverRule = constructionRule<ExtraMetaInfoRetriever>()

    @get:Rule
    val crashHandlerRule = constructionRule<AppMetricaUncaughtExceptionHandler>()

    @get:Rule
    val crashHandlerInstallerRule = constructionRule<ThreadUncaughtExceptionHandlerInstaller>()

    @get:Rule
    val selfReportRule = staticRule<AppMetricaSelfReportFacade>()

    private val reportsSender: ReportsSender = mock()
    private val pendingTasks = ArrayDeque<Runnable>()
    private val savedApiKey = "12345678-1234-1234-1234-123456789abc"
    private val explicitApiKey = "87654321-4321-4321-4321-cba987654321"

    @get:Rule
    val fieldsProviderRule = constructionRule<AppMetricaImplFieldsProvider> {
        val processConfiguration = ProcessConfiguration(ContentValues(), null)
        val reportsHandler = ReportsHandler(
            mock(),
            UnhandledExceptionEventFormer(),
            CommutationReporterEnvironment(processConfiguration),
            mock(),
            reportsSender
        )
        val startupHelper: StartupHelper = mock()
        val referrerHelper: ReferrerHelper = mock()
        val reporterFactory = ReporterFactory(context, processConfiguration, reportsHandler, mock(), startupHelper)
        on { createClientModulesInitializer(any()) } doReturn mock<ClientModulesInitializer>()
        on { createClientProcessComponents(any(), any(), any()) } doReturn ClientProcessComponents(
            processConfiguration,
            reportsHandler
        )
        on { createStartupHelper(any(), any(), any()) } doReturn startupHelper
        on { createReferrerHelper(any(), any(), any()) } doReturn referrerHelper
        on { createReporterFactory(any(), any(), any(), any(), any()) } doReturn reporterFactory
    }

    @Before
    fun setUp() {
        val executor: IHandlerExecutor = mock {
            on { handler } doReturn clientServiceLocatorRule.mainHandler
            on { post(any()) } doAnswer { pendingTasks.addLast(it.getArgument(0)) }
        }
        val locator = clientServiceLocatorRule.instance
        val executors = clientServiceLocatorRule.clientExecutorProvider
        val facadeProvider = AppMetricaFacadeProvider()
        val anonymousActivator = AnonymousClientActivator(facadeProvider, locator.sessionsTrackingManager, executors)
        whenever(locator.sessionsTrackingManager.startWatchingIfNotYet())
            .thenReturn(ActivityLifecycleManager.WatchingStatus.WATCHING)
        whenever(locator.appMetricaFacadeProvider).thenReturn(facadeProvider)
        whenever(locator.appMetricaCoreComponentsProvider).thenReturn(AppMetricaCoreComponentsProvider())
        whenever(locator.preActivationConfigurator).thenReturn(PreActivationConfigurator())
        whenever(locator.anonymousClientActivator).thenReturn(anonymousActivator)
        whenever(executors.defaultExecutor).thenReturn(executor)
        whenever(executors.getCoreInitThread(any())).thenAnswer { invocation ->
            val initTask = invocation.getArgument<Runnable>(0)
            mock<Thread> { on { start() } doAnswer { initTask.run() } }
        }
    }

    @After
    fun resetFacade() {
        AppMetricaFacade.killInstance()
    }

    @Test
    fun `switches crash reports from the default anonymous key`() {
        assertCrashReportsAcrossActivation(DefaultValues.ANONYMOUS_API_KEY, explicitCrashReporting = true)
    }

    @Test
    fun `switches crash reports from a valid saved key`() {
        saveConfig(crashReporting = true)

        assertCrashReportsAcrossActivation(savedApiKey, explicitCrashReporting = true)
    }

    @Test
    fun `starts crash reports when the saved config disabled collection`() {
        saveConfig(crashReporting = false)

        assertCrashReportsAcrossActivation(savedApiKey, anonymousCrashReporting = false, explicitCrashReporting = true)
    }

    @Test
    fun `stops crash reports when the explicit config disables collection`() {
        saveConfig(crashReporting = true)

        assertCrashReportsAcrossActivation(savedApiKey, explicitCrashReporting = false)
    }

    @Test
    fun `keeps crash reports disabled when both configs disable collection`() {
        saveConfig(crashReporting = false)

        assertCrashReportsAcrossActivation(savedApiKey, anonymousCrashReporting = false, explicitCrashReporting = false)
    }

    private fun saveConfig(crashReporting: Boolean) {
        val preferences = clientServiceLocatorRule.preferencesClientDbStorage
        val savedConfig = AppMetricaConfig.newConfigBuilder(savedApiKey).withCrashReporting(crashReporting)
        whenever(preferences.appMetricaConfig).thenReturn(savedConfig)
        whenever(preferences.appMetricaConfigSavedAt).thenReturn(System.currentTimeMillis())
    }

    private fun assertCrashReportsAcrossActivation(
        anonymousApiKey: String,
        anonymousCrashReporting: Boolean = true,
        explicitCrashReporting: Boolean,
    ) {
        val locator = clientServiceLocatorRule.instance
        locator.anonymousClientActivator.activate(context)
        while (pendingTasks.isNotEmpty()) {
            pendingTasks.removeFirst().run()
        }
        val mainReporter = mainReporterRule.constructionMock.constructed().single()
        verify(mainReporter).updateConfig(argThat { apiKey == anonymousApiKey }, any())
        val crashProcessor = crashHandlerRule.argumentInterceptor.flatArguments().single() as ICrashProcessor
        assertCrashReport(crashProcessor, "anonymous activation", anonymousApiKey.takeIf { anonymousCrashReporting })

        val config = AppMetricaConfig.newConfigBuilder(explicitApiKey)
            .withCrashReporting(explicitCrashReporting)
            .build()
        val expectedExplicitKey = explicitApiKey.takeIf { explicitCrashReporting }
        AppMetricaProxy().activate(context, config)
        assertThat(pendingTasks).hasSize(1)
        verify(mainReporter, never()).updateConfig(argThat { apiKey == explicitApiKey }, any())
        assertCrashReport(crashProcessor, "before full activation", expectedExplicitKey)

        pendingTasks.removeFirst().run()
        verify(mainReporter).updateConfig(argThat { apiKey == explicitApiKey }, any())
        assertCrashReport(crashProcessor, "after full activation", expectedExplicitKey)
    }

    private fun assertCrashReport(crashProcessor: ICrashProcessor, phase: String, expectedApiKey: String?) {
        crashProcessor.processCrash(IllegalStateException(phase), AllThreads("test process"))

        if (expectedApiKey == null) {
            verify(reportsSender, never()).sendCrash(any())
        } else {
            val reports = argumentCaptor<ReportToSend>()
            verify(reportsSender).sendCrash(reports.capture())
            val report = reports.firstValue
            assertThat(report.isCrashReport).isTrue()
            val reporterConfig = report.environment.reporterConfiguration
            assertThat(reporterConfig.reporterType).isEqualTo(CounterConfigurationReporterType.CRASH)
            assertThat(reporterConfig.apiKey).`as`(phase).isEqualTo(expectedApiKey)
        }
        clearInvocations(reportsSender)
    }
}
