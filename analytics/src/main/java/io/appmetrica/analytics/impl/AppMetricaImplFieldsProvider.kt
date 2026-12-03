package io.appmetrica.analytics.impl

import android.content.Context
import android.os.Handler
import io.appmetrica.analytics.impl.client.ProcessConfiguration
import io.appmetrica.analytics.impl.db.preferences.PreferencesClientDbStorage
import io.appmetrica.analytics.impl.modules.ModuleStatusReporter
import io.appmetrica.analytics.impl.modules.ModulesSeeker
import io.appmetrica.analytics.impl.modules.client.ClientModulesInitializer
import io.appmetrica.analytics.impl.referrer.client.ReferrerHelper
import io.appmetrica.analytics.impl.startup.StartupHelper

internal class AppMetricaImplFieldsProvider {
    fun createClientModulesInitializer(clientServiceLocator: ClientServiceLocator): ClientModulesInitializer =
        ClientModulesInitializer(
            modulesSeeker = ModulesSeeker(),
            clientSideModuleInitializer = clientServiceLocator.modulesController,
            currentProcessDetector = clientServiceLocator.currentProcessDetector,
            moduleStatusReporterProvider = ::createModuleStatusReporter
        )

    fun createClientProcessComponents(
        context: Context,
        core: IAppMetricaCore,
        receiver: DataResultReceiver.Receiver
    ): ClientProcessComponents {
        val dataResultReceiver = DataResultReceiver(core.defaultHandler, receiver)
        val processConfiguration = ProcessConfiguration(context, dataResultReceiver)
        val reportsHandler = ReportsHandler(processConfiguration, context, core.defaultExecutor)
        return ClientProcessComponents(processConfiguration, reportsHandler)
    }

    fun createStartupHelper(
        context: Context,
        reportsHandler: ReportsHandler,
        handler: Handler
    ): StartupHelper = StartupHelper(
        reportsHandler,
        ClientServiceLocator.getInstance().getStartupParams(context),
        handler
    )

    fun createReferrerHelper(
        reportsHandler: ReportsHandler,
        clientPreferences: PreferencesClientDbStorage,
        handler: Handler
    ): ReferrerHelper = ReferrerHelper(reportsHandler, clientPreferences, handler)

    fun createReporterFactory(
        context: Context,
        processConfiguration: ProcessConfiguration,
        reportsHandler: ReportsHandler,
        handler: Handler,
        startupHelper: StartupHelper
    ): ReporterFactory = ReporterFactory(context, processConfiguration, reportsHandler, handler, startupHelper)

    fun createModuleStatusReporter(context: Context): ModuleStatusReporter = ModuleStatusReporter(
        executor = ClientServiceLocator.getInstance().clientExecutorProvider.defaultExecutor,
        preferences = ClientServiceLocator.getInstance().getPreferencesClientDbStorage(context),
        modulesType = "client_modules",
    )
}
