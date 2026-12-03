package io.appmetrica.analytics.impl.modules.client

import android.content.Context
import io.appmetrica.analytics.impl.modules.ModuleStatus
import io.appmetrica.analytics.impl.modules.ModuleStatusReporter
import io.appmetrica.analytics.impl.modules.ModulesSeeker
import io.appmetrica.analytics.impl.modules.client.context.ClientContextImpl
import io.appmetrica.analytics.impl.modules.plugin.PluginModuleStatusDetector
import io.appmetrica.analytics.impl.utils.process.CurrentProcessDetector
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

internal class ClientModulesInitializerTest : CommonTest() {

    private val context: Context = mock()
    private val modulesStatus = listOf(ModuleStatus(moduleName = "native-module", loaded = true))
    private val pluginStatus = listOf(ModuleStatus(moduleName = "plugin", loaded = false))
    private val modulesSeeker: ModulesSeeker = mock {
        on { discoverClientModules() } doReturn modulesStatus
    }
    private val clientSideModuleInitializer: ClientSideModuleInitializer = mock()
    private val currentProcessDetector: CurrentProcessDetector = mock()
    private val moduleStatusReporter: ModuleStatusReporter = mock()
    private val moduleStatusReporterProvider: (Context) -> ModuleStatusReporter = mock {
        on { invoke(context) } doReturn moduleStatusReporter
    }

    @get:Rule
    val clientContextRule = constructionRule<ClientContextImpl>()
    private val clientContext: ClientContextImpl by clientContextRule

    @get:Rule
    val pluginDetectorRule = constructionRule<PluginModuleStatusDetector> {
        on { detect() } doReturn pluginStatus
    }
    private val pluginDetector: PluginModuleStatusDetector by pluginDetectorRule

    private val initializer = ClientModulesInitializer(
        modulesSeeker,
        clientSideModuleInitializer,
        currentProcessDetector,
        moduleStatusReporterProvider
    )

    @Test
    fun `main process initializes client modules before reporting combined status`() {
        whenever(currentProcessDetector.isMainProcess()).thenReturn(true)

        initializer.initialize(context)

        inOrder(
            modulesSeeker,
            clientSideModuleInitializer,
            pluginDetector,
            moduleStatusReporterProvider,
            moduleStatusReporter
        ) {
            verify(modulesSeeker).discoverClientModules()
            verify(clientSideModuleInitializer).initClientSide(clientContext)
            verify(pluginDetector).detect()
            verify(moduleStatusReporterProvider).invoke(context)
            verify(moduleStatusReporter).reportModulesStatus(modulesStatus + pluginStatus)
        }
    }

    @Test
    fun `other processes initialize client modules without reporting status`() {
        whenever(currentProcessDetector.isMainProcess()).thenReturn(false)

        initializer.initialize(context)

        inOrder(modulesSeeker, clientSideModuleInitializer) {
            verify(modulesSeeker).discoverClientModules()
            verify(clientSideModuleInitializer).initClientSide(clientContext)
        }
        assertThat(pluginDetectorRule.constructionMock.constructed()).isEmpty()
        verifyNoInteractions(moduleStatusReporterProvider, moduleStatusReporter)
    }

    @Test
    fun `main process reports plugin status when no client modules are found`() {
        whenever(currentProcessDetector.isMainProcess()).thenReturn(true)
        whenever(modulesSeeker.discoverClientModules()).thenReturn(emptyList())

        initializer.initialize(context)

        verify(moduleStatusReporter).reportModulesStatus(pluginStatus)
    }
}
