package io.appmetrica.analytics.impl

import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.crash.jvm.client.UnhandledException
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger

internal class CrashReporter(
    private val crashReporterFieldsProvider: CrashReporterFieldsProvider
) {

    private val tag = "[CrashReporter]"

    init {
        ClientServiceLocator.getInstance().reporterLifecycleListener?.onCreateCrashReporter(
            crashReporterFieldsProvider.crashReporterContext
        )
    }

    fun forConfig(config: AppMetricaConfig, updateErrorEnvironment: Boolean): IUnhandledSituationReporter {
        val reporterEnvironment = crashReporterFieldsProvider.createReporterEnvironment(config)
        if (updateErrorEnvironment) {
            config.errorEnvironment?.forEach {
                reporterEnvironment.putErrorEnvironmentValue(it.key, it.value)
            }
        }
        return IUnhandledSituationReporter { exception -> reportUnhandledException(exception, reporterEnvironment) }
    }

    private fun reportUnhandledException(
        unhandledException: UnhandledException,
        reporterEnvironment: ReporterEnvironment
    ) {
        DebugLogger.info(tag, "reportUnhandledException: %s", unhandledException.exception?.exceptionClass)
        crashReporterFieldsProvider.reportsHandler.reportCrash(unhandledException, reporterEnvironment)
        LoggerStorage.getMainPublicOrAnonymousLogger().info("Unhandled exception received: $unhandledException")
    }
}
