package io.appmetrica.analytics.impl.crash.jvm.client

import android.content.Context
import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.ClientServiceLocator
import io.appmetrica.analytics.impl.DefaultValuesForCrashReporting
import io.appmetrica.analytics.impl.IReporterFactoryProvider
import io.appmetrica.analytics.impl.crash.ApplicationCrashProcessorCreator
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger

internal class JvmCrashClientController {

    private val tag = "[JvmCrashClientController]"

    private val applicationCrashProcessorCreator = ApplicationCrashProcessorCreator()
    private val crashProcessor = CrashProcessorComposite()
    private lateinit var crashProcessorInstaller: ThreadUncaughtExceptionHandlerInstaller

    private var technicalCrashConsumersRegistered = false
    private var explicitActivationApplied = false

    @Volatile
    private var applicationCrashConfig: AppMetricaConfig? = null

    @Synchronized
    fun applyActivationConfig(
        context: Context,
        reporterFactoryProvider: IReporterFactoryProvider,
        config: AppMetricaConfig,
        isExplicitActivation: Boolean
    ) {
        if (!isExplicitActivation && explicitActivationApplied) {
            return
        }
        explicitActivationApplied = isExplicitActivation

        val logger = LoggerStorage.getMainPublicOrAnonymousLogger()
        val crashReportingEnabled =
            config.crashReporting ?: DefaultValuesForCrashReporting.DEFAULT_REPORTS_CRASHES_ENABLED
        if (crashReportingEnabled) {
            setUpCrashHandler()
            registerTechnicalCrashConsumers(context, reporterFactoryProvider)
            registerApplicationCrashConsumer(context, reporterFactoryProvider, config)
            logger.info("Register application crash handler")
        } else {
            clearCrashConsumers()
            logger.info("Disable all crash handlers")
        }
    }

    @Synchronized
    fun setUpCrashHandler() {
        if (this::crashProcessorInstaller.isInitialized) {
            DebugLogger.info(tag, "Already has been initialized")
            return
        }
        crashProcessorInstaller = ThreadUncaughtExceptionHandlerInstaller(
            AppMetricaUncaughtExceptionHandler(crashProcessor)
        )
        crashProcessorInstaller.install()
    }

    @Synchronized
    fun registerTechnicalCrashConsumers(context: Context, reporterFactoryProvider: IReporterFactoryProvider) {
        if (technicalCrashConsumersRegistered) {
            DebugLogger.info(tag, "Technical crash consumers have already been registered")
            return
        }

        DebugLogger.info(tag, "Register technical crash consumers")
        crashProcessor.register(
            ClientServiceLocator.getInstance().crashProcessorFactory.createCrashProcessors(
                context,
                reporterFactoryProvider
            )
        )
        technicalCrashConsumersRegistered = true
    }

    private fun registerApplicationCrashConsumer(
        context: Context,
        reporterFactoryProvider: IReporterFactoryProvider,
        config: AppMetricaConfig
    ) {
        if (applicationCrashConfig != null) {
            applicationCrashConfig = config
            return
        }

        DebugLogger.info(tag, "Register application crash consumer")
        val processor = applicationCrashProcessorCreator.createCrashProcessor(context, reporterFactoryProvider) {
            applicationCrashConfig
        }
        applicationCrashConfig = config
        crashProcessor.register(processor)
    }

    @Synchronized
    fun clearCrashConsumers() {
        applicationCrashConfig = null
        crashProcessor.clearAllCrashProcessors()
        technicalCrashConsumersRegistered = false
    }
}
