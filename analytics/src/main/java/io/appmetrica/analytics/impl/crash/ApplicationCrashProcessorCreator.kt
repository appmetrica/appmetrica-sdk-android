package io.appmetrica.analytics.impl.crash

import android.content.Context
import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.impl.ExtraMetaInfoRetriever
import io.appmetrica.analytics.impl.IReporterFactoryProvider
import io.appmetrica.analytics.impl.crash.jvm.client.CrashProcessor
import io.appmetrica.analytics.impl.crash.jvm.client.ICrashProcessor

internal class ApplicationCrashProcessorCreator : AppCrashProcessorCreator {

    override fun createCrashProcessor(
        context: Context,
        config: AppMetricaConfig,
        reporterFactoryProvider: IReporterFactoryProvider
    ): ICrashProcessor = createCrashProcessor(context, reporterFactoryProvider) { config }

    fun createCrashProcessor(
        context: Context,
        reporterFactoryProvider: IReporterFactoryProvider,
        configProvider: () -> AppMetricaConfig?
    ): ICrashProcessor {
        val extraMetaInfoRetriever = ExtraMetaInfoRetriever(context)
        return ICrashProcessor { exception, allThreads ->
            val config = configProvider() ?: return@ICrashProcessor
            val crash = CrashProcessor.createUnhandledException(
                exception,
                allThreads,
                config.crashTransformer,
                extraMetaInfoRetriever
            ) ?: return@ICrashProcessor
            reporterFactoryProvider.reporterFactory
                .getUnhandhedSituationReporter(config)
                .reportUnhandledException(crash)
        }
    }
}
