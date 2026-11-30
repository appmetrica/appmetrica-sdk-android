package io.appmetrica.analytics.impl.crash

import android.content.Context
import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.ICrashTransformer
import io.appmetrica.analytics.impl.ExtraMetaInfoRetriever
import io.appmetrica.analytics.impl.IReporterFactory
import io.appmetrica.analytics.impl.IReporterFactoryProvider
import io.appmetrica.analytics.impl.IUnhandledSituationReporter
import io.appmetrica.analytics.impl.TestsData
import io.appmetrica.analytics.impl.crash.jvm.client.AllThreads
import io.appmetrica.analytics.impl.crash.jvm.client.UnhandledException
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

internal class ApplicationCrashProcessorCreatorTest : CommonTest() {

    private val context = mock<Context>()
    private val factory = mock<IReporterFactory>()
    private val reporterFactoryProvider = mock<IReporterFactoryProvider> {
        on { reporterFactory } doReturn factory
    }
    private val original = IllegalStateException("original")
    private val transformed = IllegalArgumentException("transformed")
    private val allThreads = AllThreads("test process")
    private val crashTransformer = mock<ICrashTransformer>()
    private val initialConfig = AppMetricaConfig.newConfigBuilder(TestsData.UUID_API_KEY).build()
    private val updatedConfig = AppMetricaConfig.newConfigBuilder(TestsData.generateApiKey())
        .withCrashTransformer(crashTransformer)
        .build()
    private val crashReporter = mock<IUnhandledSituationReporter>()

    @get:Rule
    val extraMetaInfoRetrieverRule = constructionRule<ExtraMetaInfoRetriever>()

    @Test
    fun `uses the latest configuration and transformer on the same processor`() {
        var config = initialConfig
        val processor = ApplicationCrashProcessorCreator()
            .createCrashProcessor(context, reporterFactoryProvider) { config }
        whenever(factory.getUnhandhedSituationReporter(initialConfig)).thenReturn(crashReporter)
        whenever(factory.getUnhandhedSituationReporter(updatedConfig)).thenReturn(crashReporter)
        whenever(crashTransformer.process(original)).thenReturn(transformed)

        processor.processCrash(original, allThreads)
        config = updatedConfig
        processor.processCrash(original, allThreads)

        verify(factory).getUnhandhedSituationReporter(initialConfig)
        verify(factory).getUnhandhedSituationReporter(updatedConfig)
        verify(crashTransformer).process(original)
        val crashes = argumentCaptor<UnhandledException>()
        verify(crashReporter, times(2)).reportUnhandledException(crashes.capture())
        assertThat(crashes.allValues.map { it.exception?.message })
            .containsExactly("original", "transformed")
    }

    @Test
    fun `ignores a crash when the current transformer discards it`() {
        whenever(crashTransformer.process(original)).thenReturn(null)
        val processor = ApplicationCrashProcessorCreator()
            .createCrashProcessor(context, updatedConfig, reporterFactoryProvider)

        processor.processCrash(original, allThreads)

        verify(crashTransformer).process(original)
        verifyNoInteractions(reporterFactoryProvider)
    }

    @Test
    fun `ignores a crash when no configuration is active`() {
        val processor = ApplicationCrashProcessorCreator()
            .createCrashProcessor(context, reporterFactoryProvider) { null }

        processor.processCrash(original, allThreads)

        verifyNoInteractions(reporterFactoryProvider)
    }
}
