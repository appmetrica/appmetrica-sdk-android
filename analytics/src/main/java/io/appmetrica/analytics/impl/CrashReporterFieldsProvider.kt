package io.appmetrica.analytics.impl

import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.impl.client.ProcessConfiguration
import io.appmetrica.analytics.impl.reporter.CrashReporterContext
import io.appmetrica.analytics.internal.CounterConfiguration
import io.appmetrica.analytics.internal.CounterConfigurationReporterType

internal class CrashReporterFieldsProvider(
    private val processConfiguration: ProcessConfiguration,
    private val errorEnvironment: ErrorEnvironment,
    val reportsHandler: ReportsHandler,
) {

    fun createReporterEnvironment(config: AppMetricaConfig) = ReporterEnvironment(
        processConfiguration,
        CounterConfiguration(config, CounterConfigurationReporterType.CRASH),
        errorEnvironment,
        config.userProfileID
    )

    val crashReporterContext: CrashReporterContext
        get() = CrashReporterContext()
}
