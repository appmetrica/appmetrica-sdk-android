package io.appmetrica.analytics.impl.crash.jvm.client

import android.content.Context
import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.ClientServiceLocator
import io.appmetrica.analytics.impl.IReporterFactoryProvider
import io.appmetrica.analytics.impl.crash.ApplicationCrashProcessorCreator
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger
import io.appmetrica.analytics.testutils.ClientServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.on
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.staticRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import java.util.UUID

internal class JvmCrashClientControllerTest : CommonTest() {

    private val context: Context = mock()
    private val apiKey = UUID.randomUUID().toString()
    private val config = AppMetricaConfig.newConfigBuilder(apiKey).build()
    private val explicitConfig = AppMetricaConfig.newConfigBuilder(UUID.randomUUID().toString()).build()
    private val enabledConfig = AppMetricaConfig.newConfigBuilder(apiKey)
        .withCrashReporting(true)
        .build()
    private val disabledConfig = AppMetricaConfig.newConfigBuilder(apiKey)
        .withCrashReporting(false)
        .build()
    private val reporterFactoryProvider: IReporterFactoryProvider = mock()
    private val logger: PublicLogger = mock()
    private val applicationCrashProcessor: ICrashProcessor = mock()
    private val firstTechnicalCrashProcessor: ICrashProcessor = mock()
    private val secondTechnicalCrashProcessor: ICrashProcessor = mock()

    @get:Rule
    val loggerStorageRule = staticRule<LoggerStorage> {
        on { LoggerStorage.getMainPublicOrAnonymousLogger() } doReturn logger
    }

    @get:Rule
    val applicationCrashProcessorCreatorMockedConstructionRule = constructionRule<ApplicationCrashProcessorCreator> {
        on {
            createCrashProcessor(eq(context), eq(reporterFactoryProvider), any())
        } doReturn applicationCrashProcessor
    }
    private val applicationCrashProcessorCreator by applicationCrashProcessorCreatorMockedConstructionRule

    @get:Rule
    val appMetricaUncaughtExceptionHandlerMockedConstructionRule =
        constructionRule<AppMetricaUncaughtExceptionHandler>()
    private val appMetricaUncaughtExceptionHandler by appMetricaUncaughtExceptionHandlerMockedConstructionRule

    @get:Rule
    val clientServiceLocatorRule = ClientServiceLocatorRule()

    @get:Rule
    val crashProcessorCompositeMockedConstructionRule = constructionRule<CrashProcessorComposite>()
    val crashProcessorComposite: CrashProcessorComposite by crashProcessorCompositeMockedConstructionRule

    @get:Rule
    val crashProcessorInstallerRule = constructionRule<ThreadUncaughtExceptionHandlerInstaller>()
    private val crashProcessorInstaller: ThreadUncaughtExceptionHandlerInstaller by crashProcessorInstallerRule

    private val jvmCrashClientController: JvmCrashClientController by setUp { JvmCrashClientController() }

    @Before
    fun setUp() {
        whenever(
            ClientServiceLocator.getInstance().crashProcessorFactory.createCrashProcessors(
                context,
                reporterFactoryProvider
            )
        ).thenReturn(listOf(firstTechnicalCrashProcessor, secondTechnicalCrashProcessor))
    }

    @Test
    fun setUpCrashHandler() {
        jvmCrashClientController.setUpCrashHandler()

        verify(crashProcessorInstaller).install()
        assertThat(crashProcessorInstallerRule.constructionMock.constructed()).hasSize(1)
        assertThat(crashProcessorInstallerRule.argumentInterceptor.flatArguments())
            .containsExactly(appMetricaUncaughtExceptionHandler)
        assertThat(appMetricaUncaughtExceptionHandlerMockedConstructionRule.argumentInterceptor.flatArguments())
            .containsExactly(crashProcessorComposite)

        clearInvocations(crashProcessorInstaller)
        jvmCrashClientController.setUpCrashHandler()
        verifyNoInteractions(crashProcessorInstaller)
        assertThat(crashProcessorInstallerRule.constructionMock.constructed()).hasSize(1)
    }

    @Test
    fun `anonymous activation registers technical consumers before the application consumer`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, config, false)

        inOrder(crashProcessorComposite) {
            verify(crashProcessorComposite)
                .register(listOf(firstTechnicalCrashProcessor, secondTechnicalCrashProcessor))
            verify(crashProcessorComposite).register(applicationCrashProcessor)
        }
        verifyNoMoreInteractions(crashProcessorComposite)
    }

    @Test
    fun `explicit activation registers technical consumers before the application consumer`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, enabledConfig, true)

        inOrder(crashProcessorComposite) {
            verify(crashProcessorComposite)
                .register(listOf(firstTechnicalCrashProcessor, secondTechnicalCrashProcessor))
            verify(crashProcessorComposite).register(applicationCrashProcessor)
        }
        verifyNoMoreInteractions(crashProcessorComposite)
    }

    @Test
    fun `activation with crash reporting disabled clears crash consumers`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, disabledConfig, true)

        inOrder(crashProcessorComposite, logger) {
            verify(crashProcessorComposite).clearAllCrashProcessors()
            verify(logger).info("Disable all crash handlers")
        }
        verifyNoMoreInteractions(crashProcessorComposite)
    }

    @Test
    fun `activation uses the current main logger after it changes`() {
        val mainLogger: PublicLogger = mock()
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, config, false)

        loggerStorageRule.staticMock.on { LoggerStorage.getMainPublicOrAnonymousLogger() } doReturn mainLogger
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, disabledConfig, true)

        verify(logger).info("Register application crash handler")
        verify(mainLogger).info("Disable all crash handlers")
        verifyNoMoreInteractions(logger, mainLogger)
    }

    @Test
    fun registerTechnicalCrashConsumers() {
        jvmCrashClientController.setUpCrashHandler()
        jvmCrashClientController.registerTechnicalCrashConsumers(context, reporterFactoryProvider)
        verify(crashProcessorComposite)
            .register(listOf(firstTechnicalCrashProcessor, secondTechnicalCrashProcessor))
    }

    @Test
    fun `registerTechnicalCrashConsumers twice`() {
        jvmCrashClientController.setUpCrashHandler()
        jvmCrashClientController.registerTechnicalCrashConsumers(context, reporterFactoryProvider)
        clearInvocations(crashProcessorComposite)
        jvmCrashClientController.registerTechnicalCrashConsumers(context, reporterFactoryProvider)
        verifyNoInteractions(crashProcessorComposite)
    }

    @Test
    fun `explicit activation updates the registered application consumer`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, config, false)
        val configProvider = argumentCaptor<() -> AppMetricaConfig?>()
        verify(applicationCrashProcessorCreator)
            .createCrashProcessor(eq(context), eq(reporterFactoryProvider), configProvider.capture())
        assertThat(configProvider.firstValue()).isSameAs(config)

        clearInvocations(crashProcessorComposite, applicationCrashProcessorCreator)
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, explicitConfig, true)

        assertThat(configProvider.firstValue()).isSameAs(explicitConfig)
        verifyNoInteractions(crashProcessorComposite, applicationCrashProcessorCreator)
    }

    @Test
    fun `late anonymous activation does not disable explicit crash collection`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, enabledConfig, true)
        clearInvocations(crashProcessorComposite)

        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, disabledConfig, false)

        verifyNoInteractions(crashProcessorComposite)
    }

    @Test
    fun `late anonymous activation does not enable disabled explicit crash collection`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, disabledConfig, true)
        clearInvocations(crashProcessorComposite)

        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, enabledConfig, false)

        verifyNoInteractions(crashProcessorComposite)
    }

    @Test
    fun `explicit activation enables crash collection after disabled anonymous activation`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, disabledConfig, false)
        clearInvocations(crashProcessorComposite)

        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, explicitConfig, true)

        verify(crashProcessorComposite).register(listOf(firstTechnicalCrashProcessor, secondTechnicalCrashProcessor))
        verify(crashProcessorComposite).register(applicationCrashProcessor)
        verifyNoMoreInteractions(crashProcessorComposite)
    }

    @Test
    fun clearCrashConsumers() {
        jvmCrashClientController.clearCrashConsumers()
        verify(crashProcessorComposite).clearAllCrashProcessors()
    }

    @Test
    fun `clearCrashConsumers and register again`() {
        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, config, false)
        jvmCrashClientController.clearCrashConsumers()

        clearInvocations(crashProcessorComposite)

        jvmCrashClientController.applyActivationConfig(context, reporterFactoryProvider, explicitConfig, true)

        verify(crashProcessorComposite).register(listOf(firstTechnicalCrashProcessor, secondTechnicalCrashProcessor))
        verify(crashProcessorComposite).register(applicationCrashProcessor)
    }
}
