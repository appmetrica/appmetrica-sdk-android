package io.appmetrica.analytics.impl.modules.client

import android.content.Context
import io.appmetrica.analytics.impl.modules.ModuleStatusReporter
import io.appmetrica.analytics.impl.modules.ModulesSeeker
import io.appmetrica.analytics.impl.modules.client.context.ClientContextImpl
import io.appmetrica.analytics.impl.modules.plugin.KnownPluginModuleDescriptors
import io.appmetrica.analytics.impl.modules.plugin.PluginModuleStatusDetector
import io.appmetrica.analytics.impl.utils.process.CurrentProcessDetector

internal class ClientModulesInitializer(
    private val modulesSeeker: ModulesSeeker,
    private val clientSideModuleInitializer: ClientSideModuleInitializer,
    private val currentProcessDetector: CurrentProcessDetector,
    private val moduleStatusReporterProvider: (Context) -> ModuleStatusReporter
) {

    fun initialize(context: Context) {
        val modulesStatus = modulesSeeker.discoverClientModules()
        clientSideModuleInitializer.initClientSide(ClientContextImpl(context))
        if (currentProcessDetector.isMainProcess()) {
            val pluginStatus = PluginModuleStatusDetector(KnownPluginModuleDescriptors.ALL).detect()
            moduleStatusReporterProvider(context).reportModulesStatus(modulesStatus + pluginStatus)
        }
    }
}
