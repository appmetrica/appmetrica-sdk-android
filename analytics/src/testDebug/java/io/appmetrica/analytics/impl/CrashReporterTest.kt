package io.appmetrica.analytics.impl

import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.crash.jvm.client.ThrowableModel
import io.appmetrica.analytics.impl.crash.jvm.client.UnhandledException
import io.appmetrica.analytics.impl.reporter.CrashReporterContext
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger
import io.appmetrica.analytics.testutils.ClientServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.on
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.staticRule
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.util.UUID

internal class CrashReporterTest : CommonTest() {

    private val config = AppMetricaConfig.newConfigBuilder(UUID.randomUUID().toString())
        .withErrorEnvironmentValue("screen", "startup")
        .build()

    private val reporterEnvironment: ReporterEnvironment = mock()
    private val cashReporterContext: CrashReporterContext = mock()
    private val reportsHandler: ReportsHandler = mock()

    private val crashReporterFieldsProvider: CrashReporterFieldsProvider = mock {
        on { createReporterEnvironment(any()) } doReturn reporterEnvironment
        on { crashReporterContext } doReturn cashReporterContext
        on { reportsHandler } doReturn reportsHandler
    }

    private val throwable: ThrowableModel = mock()
    private val unhandledException = UnhandledException(
        throwable,
        null,
        null,
        null,
        null,
        null,
        null,
        null
    )

    @get:Rule
    val clientServiceLocatorRule = ClientServiceLocatorRule()

    private val logger: PublicLogger = mock()

    @get:Rule
    val loggerStorageMockedStaticRule = staticRule<LoggerStorage> {
        on { LoggerStorage.getMainPublicOrAnonymousLogger() } doReturn logger
    }

    private val crashReporter by setUp { CrashReporter(crashReporterFieldsProvider) }

    @Test
    fun constructor() {
        verify(ClientServiceLocator.getInstance().reporterLifecycleListener)!!
            .onCreateCrashReporter(cashReporterContext)
    }

    @Test
    fun `constructor if no reporter lifecycle listener`() {
        clearInvocations(ClientServiceLocator.getInstance().reporterLifecycleListener)
        whenever(ClientServiceLocator.getInstance().reporterLifecycleListener).thenReturn(null)
        CrashReporter(crashReporterFieldsProvider)
    }

    @Test
    fun reportUnhandledException() {
        crashReporter.forConfig(config).reportUnhandledException(unhandledException)
        verify(crashReporterFieldsProvider).createReporterEnvironment(config)
        verify(reportsHandler).reportCrash(unhandledException, reporterEnvironment)
        verify(logger).info("Unhandled exception received: $unhandledException")
    }

    @Test
    fun `binding configuration with environment values leaves shared environment untouched`() {
        crashReporter.forConfig(config)
        verifyNoInteractions(reporterEnvironment)
    }
}
