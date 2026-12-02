package io.appmetrica.analytics.impl

import android.content.Context
import android.location.Location
import android.os.Bundle
import android.os.Handler
import io.appmetrica.analytics.AdvIdentifiersResult
import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.AppMetricaLibraryAdapterConfig
import io.appmetrica.analytics.DeferredDeeplinkListener
import io.appmetrica.analytics.DeferredDeeplinkParametersListener
import io.appmetrica.analytics.ReporterConfig
import io.appmetrica.analytics.StartupParamsCallback
import io.appmetrica.analytics.ValidationException
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.client.ProcessConfiguration
import io.appmetrica.analytics.impl.crash.jvm.client.JvmCrashClientController
import io.appmetrica.analytics.impl.db.preferences.PreferencesClientDbStorage
import io.appmetrica.analytics.impl.modules.ModuleStatus
import io.appmetrica.analytics.impl.modules.ModuleStatusReporter
import io.appmetrica.analytics.impl.modules.ModulesSeeker
import io.appmetrica.analytics.impl.modules.client.ClientModulesController
import io.appmetrica.analytics.impl.modules.client.context.ClientContextImpl
import io.appmetrica.analytics.impl.modules.plugin.PluginModuleStatusDetector
import io.appmetrica.analytics.impl.referrer.client.ReferrerHelper
import io.appmetrica.analytics.impl.startup.StartupHelper
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger
import io.appmetrica.analytics.testutils.ClientServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.on
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.staticRule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever
import java.util.UUID

internal class AppMetricaImplTest : CommonTest() {

    private val context: Context = mock()

    private val defaultHandler: Handler = mock()
    private val appOpenWatcher: AppOpenWatcher = mock()
    private val jvmCrashClientController: JvmCrashClientController = mock()

    private val appmetricaCore: IAppMetricaCore = mock {
        on { defaultHandler } doReturn defaultHandler
        on { appOpenWatcher } doReturn appOpenWatcher
        on { jvmCrashClientController } doReturn jvmCrashClientController
    }

    @get:Rule
    val clientServiceLocatorRule = ClientServiceLocatorRule()
    private val clientPreferences: PreferencesClientDbStorage by setUp {
        ClientServiceLocator.getInstance().getPreferencesClientDbStorage(context)
    }
    private val modulesController: ClientModulesController by setUp {
        ClientServiceLocator.getInstance().modulesController
    }

    private val configExtension: AppMetricaConfigExtension = mock()
    private val defaultOneShotMetricaConfig: DefaultOneShotMetricaConfig by setUp {
        whenever(ClientServiceLocator.getInstance().defaultOneShotConfig.configExtension())
            .thenReturn(configExtension)
        whenever(ClientServiceLocator.getInstance().defaultOneShotConfig.mergeWithAnonymousConfig(anonymousConfig))
            .thenReturn(anonymousConfig)
        ClientServiceLocator.getInstance().defaultOneShotConfig
    }

    private val sessionsTrackingManager: SessionsTrackingManager by setUp {
        ClientServiceLocator.getInstance().sessionsTrackingManager.also {
            whenever(it.startWatchingIfNotYet())
                .thenReturn(ActivityLifecycleManager.WatchingStatus.WATCHING)
        }
    }

    private val modulesStatus = listOf(mock<ModuleStatus>(), mock<ModuleStatus>())
    private val pluginModulesStatus = listOf(mock<ModuleStatus>(), mock<ModuleStatus>())

    @get:Rule
    val modulesSeekerConstructionRule = constructionRule<ModulesSeeker> {
        on { discoverClientModules() } doReturn modulesStatus
    }
    private val modulesSeeker: ModulesSeeker by modulesSeekerConstructionRule

    @get:Rule
    val pluginModuleStatusDetectorConstructionRule = constructionRule<PluginModuleStatusDetector> {
        on { detect() } doReturn pluginModulesStatus
    }

    @get:Rule
    val clientContextImplMockedConstructionRule = constructionRule<ClientContextImpl>()
    private val clientContextImpl: ClientContextImpl by clientContextImplMockedConstructionRule

    private val anonymousConfig: AppMetricaConfig =
        AppMetricaConfig.newConfigBuilder(UUID.randomUUID().toString()).build()

    private val appMetricaLibraryAdapterConfig: AppMetricaLibraryAdapterConfig = mock()

    @get:Rule
    val anonymousConfigProviderMockedConstructionRule =
        constructionRule<AppMetricaConfigForAnonymousActivationProvider> {
            on { getConfig(appMetricaLibraryAdapterConfig) } doReturn anonymousConfig
        }

    private val apiKey = UUID.randomUUID().toString()

    private val config = AppMetricaConfig.newConfigBuilder(apiKey)
        .withLocationTracking(true)
        .withAdvIdentifiersTracking(true)
        .withDataSendingEnabled(true)
        .withSessionsAutoTrackingEnabled(true)
        .withLogs()
        .build()

    private val configWithDisabled = AppMetricaConfig.newConfigBuilder(apiKey)
        .withAnrMonitoring(false)
        .withCrashReporting(false)
        .withDataSendingEnabled(false)
        .withLocationTracking(false)
        .withAdvIdentifiersTracking(false)
        .withSessionsAutoTrackingEnabled(false)
        .build()

    private val profileId = "user_profile_id"
    private val configWithProfileId = AppMetricaConfig.newConfigBuilder(apiKey)
        .withUserProfileID(profileId)
        .build()

    private val publicLogger: PublicLogger = mock()
    private val publicOrAnonymousLogger: PublicLogger = mock()

    @get:Rule
    val loggerStorageMockedStaticRule = staticRule<LoggerStorage> {
        on { LoggerStorage.getOrCreateMainPublicLogger(apiKey) } doReturn publicLogger
        on { LoggerStorage.getMainPublicOrAnonymousLogger() } doReturn publicOrAnonymousLogger
        on { LoggerStorage.getOrCreatePublicLogger(apiKey) } doReturn publicLogger
    }

    private val processConfiguration: ProcessConfiguration = mock()

    private val reportsHandler: ReportsHandler = mock()
    private val startupHelper: StartupHelper = mock()
    private val referrerHelper: ReferrerHelper = mock()

    private val reporterFromConsumerProvider: MainReporter = mock()

    @get:Rule
    val mainReporterApiConsumerProviderMockedConstructionRule = constructionRule<MainReporterApiConsumerProvider> {
        on { mainReporter } doReturn reporterFromConsumerProvider
    }

    private val mainReporter: MainReporter = mock()
    private val anonymousMainReporter: MainReporter = mock()

    private val reporterFactory: ReporterFactory = mock {
        on { buildOrUpdateMainReporter(config, publicLogger, configExtension) } doReturn mainReporter
        on {
            buildOrUpdateMainReporter(configWithDisabled, publicLogger, configExtension)
        } doReturn mainReporter
        on {
            buildOrUpdateMainReporter(configWithProfileId, publicLogger, configExtension)
        } doReturn mainReporter
        on {
            buildOrUpdateAnonymousMainReporter(anonymousConfig, publicOrAnonymousLogger, configExtension)
        } doReturn anonymousMainReporter
    }

    private val moduleStatusReporter: ModuleStatusReporter = mock()

    @get:Rule
    val fieldsProviderMockedConstructionRule = constructionRule<AppMetricaImplFieldsProvider> {
        on {
            createClientProcessComponents(eq(context), eq(appmetricaCore), any())
        } doReturn ClientProcessComponents(processConfiguration, reportsHandler)
        on { createStartupHelper(context, reportsHandler, defaultHandler) } doReturn startupHelper
        on { createReferrerHelper(reportsHandler, clientPreferences, defaultHandler) } doReturn referrerHelper
        on {
            createReporterFactory(context, processConfiguration, reportsHandler, defaultHandler, startupHelper)
        } doReturn reporterFactory
        on { createModuleStatusReporter(context) } doReturn moduleStatusReporter
    }
    private val fieldsProvider: AppMetricaImplFieldsProvider by fieldsProviderMockedConstructionRule

    private val impl: AppMetricaImpl by setUp {
        whenever(clientServiceLocatorRule.currentProcessDetector.isMainProcess()).thenReturn(true)
        AppMetricaImpl(context, appmetricaCore)
    }

    @Test
    fun `constructor modules registration`() {
        inOrder(modulesSeeker, modulesController, moduleStatusReporter, fieldsProvider) {
            verify(modulesSeeker).discoverClientModules()
            verify(modulesController).initClientSide(clientContextImpl)
            verify(moduleStatusReporter).reportModulesStatus(modulesStatus + pluginModulesStatus)
            verify(fieldsProvider).createClientProcessComponents(context, appmetricaCore, impl)
        }
    }

    @Test
    fun `constructor does not report module status in non-main process`() {
        whenever(clientServiceLocatorRule.currentProcessDetector.isMainProcess()).thenReturn(false)
        clearInvocations(moduleStatusReporter)
        AppMetricaImpl(context, appmetricaCore)
        verify(moduleStatusReporter, never()).reportModulesStatus(any())
    }

    @Test
    fun `constructor set reportsHandler to defaultOneShotMetricaConfig`() {
        inOrder(defaultOneShotMetricaConfig, fieldsProvider) {
            verify(defaultOneShotMetricaConfig).setReportsHandler(reportsHandler)
            verify(fieldsProvider).createStartupHelper(context, reportsHandler, defaultHandler)
        }
    }

    @Test
    fun `constructor set startupParamsProvider to reportsHandler`() {
        inOrder(reportsHandler, fieldsProvider) {
            verify(reportsHandler).setStartupParamsProvider(startupHelper)
            verify(fieldsProvider).createReferrerHelper(reportsHandler, clientPreferences, defaultHandler)
            verify(fieldsProvider).createReporterFactory(
                context,
                processConfiguration,
                reportsHandler,
                defaultHandler,
                startupHelper
            )
        }
    }

    @Test
    fun `activate - request referrer`() {
        impl.activate(config)
        verify(referrerHelper).maybeRequestReferrer()
    }

    @Test
    fun `activate twice - request referrer`() {
        impl.activate(config)
        clearInvocations(referrerHelper)
        verifyNoInteractions(referrerHelper)
    }

    @Test
    fun `activate anonymously - mergeWithAnonymousConfig is called with anonymous config`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(defaultOneShotMetricaConfig).mergeWithAnonymousConfig(anonymousConfig)
    }

    @Test
    fun `anonymous reporter creation uses environment from the current process`() {
        val savedConfig = AppMetricaConfig.newConfigBuilder(apiKey)
            .withErrorEnvironmentValue("saved", "old")
            .build()
        whenever(defaultOneShotMetricaConfig.mergeWithAnonymousConfig(anonymousConfig))
            .thenReturn(savedConfig)
        val environment = clientServiceLocatorRule.instance.errorEnvironment
        environment.put("current", "new")
        var environmentAtReporterCreation: String? = null
        doAnswer {
            environmentAtReporterCreation = environment.toJsonString()
            anonymousMainReporter
        }.whenever(reporterFactory)
            .buildOrUpdateAnonymousMainReporter(savedConfig, publicOrAnonymousLogger, configExtension)

        impl.activateAnonymously(appMetricaLibraryAdapterConfig)

        assertThat(environmentAtReporterCreation).isEqualTo("""{"current":"new"}""")
    }

    @Test
    fun `activate anonymously - request referrer`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(referrerHelper).maybeRequestReferrer()
    }

    @Test
    fun `activate anonymously twice - request referrer`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(referrerHelper)
        verifyNoInteractions(referrerHelper)
    }

    @Test
    fun `activate after activate anonymously - request referrer`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(referrerHelper)
        impl.activate(config)
        verifyNoInteractions(referrerHelper)
    }

    @Test
    fun `activate anonymously after activate - request referrer`() {
        impl.activate(config)
        clearInvocations(referrerHelper)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(referrerHelper)
    }

    @Test
    fun `activate - setup startup helper`() {
        impl.activate(config)
        verify(startupHelper).setPublicLogger(publicLogger)
        verify(startupHelper).applyConfig(config)
        verify(startupHelper).refresh()
        verifyNoMoreInteractions(startupHelper)
    }

    @Test
    fun `activation applies startup parameters before refresh`() {
        val customHosts = listOf("https://startup.example.org")
        val clids = mapOf("clid0" to "123", "clid1" to "456")
        val startupConfig = AppMetricaConfig.newConfigBuilder(apiKey)
            .withCustomHosts(customHosts)
            .withAdditionalConfig("YMM_clids", clids)
            .withAdditionalConfig("YMM_distributionReferrer", "distribution-referrer")
            .build()
        whenever(reporterFactory.buildOrUpdateMainReporter(startupConfig, publicLogger, configExtension))
            .thenReturn(mainReporter)

        impl.activate(startupConfig)

        inOrder(startupHelper, reporterFactory) {
            verify(startupHelper).setPublicLogger(publicLogger)
            verify(startupHelper).applyConfig(startupConfig)
            verify(reporterFactory).buildOrUpdateMainReporter(startupConfig, publicLogger, configExtension)
            verify(startupHelper).refresh()
        }
        verifyNoMoreInteractions(startupHelper)
    }

    @Test
    fun `activation queues privacy configuration and main reporter before startup`() {
        val privacyConfig = AppMetricaConfig.newConfigBuilder(apiKey)
            .withLocationTracking(false)
            .withDataSendingEnabled(false)
            .withAdvIdentifiersTracking(false)
            .build()
        whenever(reporterFactory.buildOrUpdateMainReporter(privacyConfig, publicLogger, configExtension))
            .thenReturn(mainReporter)

        impl.activate(privacyConfig)

        inOrder(reportsHandler, reporterFactory, startupHelper) {
            verify(reportsHandler).updatePreActivationConfig(false, false, false, true)
            verify(reporterFactory).buildOrUpdateMainReporter(privacyConfig, publicLogger, configExtension)
            verify(startupHelper).refresh()
        }
    }

    @Test
    fun `activate twice - setup startup helper`() {
        impl.activate(config)
        clearInvocations(startupHelper)
        impl.activate(config)
        verifyNoInteractions(startupHelper)
    }

    @Test
    fun `activate anonymously - setup startup helper`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(startupHelper).setPublicLogger(publicOrAnonymousLogger)
        verify(startupHelper).applyConfig(anonymousConfig)
        verify(startupHelper).refresh()
        verifyNoMoreInteractions(startupHelper)
    }

    @Test
    fun `activate anonymously - sets library adapter custom hosts from config`() {
        val customHosts = listOf("host1", "host2")
        val configWithHosts = AppMetricaLibraryAdapterConfig.newConfigBuilder()
            .withCustomHosts(customHosts)
            .build()
        val anonymousConfigProvider =
            anonymousConfigProviderMockedConstructionRule.constructionMock.constructed().first()
        whenever(anonymousConfigProvider.getConfig(configWithHosts)).thenReturn(anonymousConfig)
        impl.activateAnonymously(configWithHosts)
        verify(startupHelper).updateLibraryAdapterCustomHosts(customHosts)
        inOrder(startupHelper, reportsHandler, reporterFactory) {
            verify(startupHelper).updateLibraryAdapterCustomHosts(customHosts)
            verify(reportsHandler).updatePreActivationConfig(null, null, null, false)
            verify(reporterFactory)
                .buildOrUpdateAnonymousMainReporter(anonymousConfig, publicOrAnonymousLogger, configExtension)
            verify(startupHelper).refresh()
        }

        verify(startupHelper).refresh()
        clearInvocations(startupHelper, reporterFactory)
        impl.activateAnonymously(configWithHosts)
        inOrder(reporterFactory, startupHelper) {
            verify(startupHelper).updateLibraryAdapterCustomHosts(customHosts)
            verify(reporterFactory)
                .buildOrUpdateAnonymousMainReporter(anonymousConfig, publicOrAnonymousLogger, configExtension)
            verify(startupHelper).refresh()
        }
        verifyNoMoreInteractions(startupHelper)
    }

    @Test
    fun `anonymous activation with hosts after ordinary activation refreshes after reporter update`() {
        val customHosts = listOf("host1", "host2")
        val configWithHosts = AppMetricaLibraryAdapterConfig.newConfigBuilder()
            .withCustomHosts(customHosts)
            .build()
        val anonymousConfigProvider =
            anonymousConfigProviderMockedConstructionRule.constructionMock.constructed().first()
        whenever(anonymousConfigProvider.getConfig(configWithHosts)).thenReturn(anonymousConfig)
        impl.activate(config)
        clearInvocations(startupHelper, reportsHandler, reporterFactory)

        impl.activateAnonymously(configWithHosts)

        inOrder(startupHelper, reporterFactory) {
            verify(startupHelper).updateLibraryAdapterCustomHosts(customHosts)
            verify(reporterFactory)
                .buildOrUpdateAnonymousMainReporter(anonymousConfig, publicOrAnonymousLogger, configExtension)
            verify(startupHelper).refresh()
        }
        verifyNoMoreInteractions(startupHelper)
        verifyNoInteractions(reportsHandler)
    }

    @Test
    fun `setLibraryAdapterCustomHosts forwards null empty and repeated hosts`() {
        val customHosts = listOf("host1", "host2")
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        for (hosts in listOf(null, emptyList(), customHosts, customHosts)) {
            clearInvocations(startupHelper)

            impl.setLibraryAdapterCustomHosts(hosts)

            inOrder(startupHelper) {
                verify(startupHelper).updateLibraryAdapterCustomHosts(hosts)
                verify(startupHelper).refresh()
            }
            verifyNoMoreInteractions(startupHelper)
        }
    }

    @Test
    fun `activate anonymously twice - setup startup helper`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(startupHelper)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(startupHelper)
    }

    @Test
    fun `activate anonymously after activate - setup startup helper`() {
        impl.activate(config)
        clearInvocations(startupHelper)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(startupHelper)
    }

    @Test
    fun `activate after activate anonymously - setup startup helper`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(startupHelper)
        impl.activate(config)
        verify(startupHelper).setPublicLogger(publicLogger)
        verify(startupHelper).applyConfig(config)
        verify(startupHelper).refresh()
        verifyNoMoreInteractions(startupHelper)
    }

    @Test
    fun `activate - update process configuration`() {
        impl.activate(config)
        verify(processConfiguration).update(config)
    }

    @Test
    fun `activate twice - update process configuration`() {
        impl.activate(config)
        clearInvocations(processConfiguration)
        impl.activate(config)
        verifyNoInteractions(processConfiguration)
    }

    @Test
    fun `activate anonymously - update process configuration`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(processConfiguration).update(anonymousConfig)
    }

    @Test
    fun `activate anonymously twice - update process configuration`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(processConfiguration)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(processConfiguration)
    }

    @Test
    fun `activate anonymously after activate - update process configuration`() {
        impl.activate(config)
        clearInvocations(processConfiguration)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(processConfiguration)
    }

    @Test
    fun `activate after activate anonymously - update process configuration`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(processConfiguration)
        impl.activate(config)
        verify(processConfiguration).update(config)
    }

    @Test
    fun `activate - setup logger`() {
        impl.activate(config)
        verify(publicLogger).setEnabled(true)
        verify(publicOrAnonymousLogger, never()).setEnabled(any())
    }

    @Test
    fun `activate - setup logger if disabled`() {
        impl.activate(configWithDisabled)
        verify(publicLogger).setEnabled(false)
        verify(publicOrAnonymousLogger, never()).setEnabled(false)
    }

    @Test
    fun `activate anonymously - setup logger`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(publicLogger)
        verify(publicOrAnonymousLogger).setEnabled(false)
        verify(publicLogger, never()).setEnabled(any())
    }

    @Test
    fun `activate twice - setup logger`() {
        impl.activate(config)
        clearInvocations(publicLogger)
        impl.activate(config)
        verify(publicLogger, never()).setEnabled(any())
        verify(publicOrAnonymousLogger, never()).setEnabled(any())
    }

    @Test
    fun `activate anonymously twice - setup logger`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(publicOrAnonymousLogger)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(publicLogger, never()).setEnabled(any())
        verify(publicOrAnonymousLogger, never()).setEnabled(any())
    }

    @Test
    fun `activate after activate anonymously - setup logger`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(publicLogger, publicOrAnonymousLogger)
        impl.activate(config)
        verify(publicLogger).setEnabled(true)
        verify(publicOrAnonymousLogger, never()).setEnabled(any())
    }

    @Test
    fun `activate after activate anonymously - setup logger if disabled`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(publicLogger, publicOrAnonymousLogger)
        impl.activate(config)
        verify(publicLogger).setEnabled(true)
        verify(publicOrAnonymousLogger, never()).setEnabled(any())
    }

    @Test
    fun `activate anonymously after activate - setup logger`() {
        impl.activate(config)
        clearInvocations(publicLogger, publicOrAnonymousLogger)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(publicLogger, never()).setEnabled(any())
        verify(publicOrAnonymousLogger, never()).setEnabled(any())
    }

    @Test
    fun `activate - save config`() {
        impl.activate(config)
        verify(clientPreferences).saveAppMetricaConfig(config)
    }

    @Test
    fun `activate twice - save config`() {
        impl.activate(config)
        clearInvocations(clientPreferences)
        impl.activate(config)
        verify(clientPreferences, never()).saveAppMetricaConfig(any())
    }

    @Test
    fun `activate anonymously - save config`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(clientPreferences, never()).saveAppMetricaConfig(any())
    }

    @Test
    fun `activate anonymously twice - save config`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(clientPreferences, never()).saveAppMetricaConfig(any())
    }

    @Test
    fun `activate after activate anonymously - save config`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(clientPreferences)
        impl.activate(config)
        verify(clientPreferences).saveAppMetricaConfig(config)
    }

    @Test
    fun `activate anonymously after activate - save config`() {
        impl.activate(config)
        clearInvocations(clientPreferences)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(clientPreferences, never()).saveAppMetricaConfig(any())
    }

    @Test
    fun `activate - jvm crash controller`() {
        impl.activate(config)
        inOrder(publicLogger, jvmCrashClientController, reporterFactory) {
            verify(publicLogger).setEnabled(true)
            verify(jvmCrashClientController).applyActivationConfig(context, impl, config, true)
            verify(reporterFactory).buildOrUpdateMainReporter(config, publicLogger, configExtension)
        }
        verifyNoMoreInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate with disabled = jvm crash controller`() {
        impl.activate(configWithDisabled)
        verify(jvmCrashClientController).applyActivationConfig(context, impl, configWithDisabled, true)
        verifyNoMoreInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate twice - jvm crash controller`() {
        impl.activate(config)
        clearInvocations(jvmCrashClientController)
        impl.activate(config)
        verifyNoInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate anonymously - jvm crash controller`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(jvmCrashClientController).applyActivationConfig(context, impl, anonymousConfig, false)
        verifyNoMoreInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate anonymously twice - jvm crash controller`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(jvmCrashClientController)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(jvmCrashClientController)
        impl.activate(config)
        inOrder(reporterFactory, jvmCrashClientController, mainReporter) {
            verify(reporterFactory).buildOrUpdateMainReporter(config, publicLogger, configExtension)
            verify(jvmCrashClientController).applyActivationConfig(context, impl, config, true)
            verify(mainReporter).onActivationUpdated()
        }
        verifyNoMoreInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate after activate anonymously - jvm crash controller if disabled`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(jvmCrashClientController)
        impl.activate(configWithDisabled)
        verify(jvmCrashClientController).applyActivationConfig(context, impl, configWithDisabled, true)
        verifyNoMoreInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate anonymously after activate - jvm crash controller`() {
        impl.activate(config)
        clearInvocations(jvmCrashClientController)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(jvmCrashClientController)
    }

    @Test
    fun `activate anonymously - session auto tracking`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(sessionsTrackingManager).startWatchingIfNotYet()
    }

    @Test
    fun `activate anonymously twice - session auto tracking`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(sessionsTrackingManager)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(sessionsTrackingManager)
    }

    @Test
    fun `activate - session auto tracking enabled`() {
        impl.activate(config)
        verify(sessionsTrackingManager).startWatchingIfNotYet()
    }

    @Test
    fun `activate - session auto tracking disabled`() {
        impl.activate(configWithDisabled)
        verify(sessionsTrackingManager).stopWatchingIfHasAlreadyBeenStarted()
    }

    @Test
    fun `activate twice - session auto tracking`() {
        impl.activate(config)
        clearInvocations(sessionsTrackingManager)
        impl.activate(config)
        verifyNoInteractions(sessionsTrackingManager)
    }

    @Test
    fun `activate anonymously after activate - session auto tracking`() {
        impl.activate(config)
        clearInvocations(sessionsTrackingManager)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verifyNoInteractions(sessionsTrackingManager)
    }

    @Test
    fun `activate after activate anonymously - session auto tracking enabled`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(sessionsTrackingManager)
        impl.activate(config)
        verify(sessionsTrackingManager).startWatchingIfNotYet()
    }

    @Test
    fun `activate after activate anonymously - session auto tracking disabled`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(sessionsTrackingManager)
        impl.activate(configWithDisabled)
        verify(sessionsTrackingManager).stopWatchingIfHasAlreadyBeenStarted()
    }

    @Test
    fun `activate - update pre activation settings`() {
        impl.activate(config)
        verify(reportsHandler).updatePreActivationConfig(true, true, true, true)
    }

    @Test
    fun `activate - update pre activation settings if disabled`() {
        impl.activate(configWithDisabled)
        verify(reportsHandler).updatePreActivationConfig(false, false, false, true)
    }

    @Test
    fun `activate twice - update pre activation settings`() {
        impl.activate(config)
        clearInvocations(reportsHandler)
        impl.activate(config)
        verify(reportsHandler, never()).updatePreActivationConfig(any(), any(), any(), any())
    }

    @Test
    fun `activate anonymously - update pre activate settings`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(reportsHandler).updatePreActivationConfig(null, null, null, false)
    }

    @Test
    fun `activate anonymously twice - update pre activation settings`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(reportsHandler)
        verify(reportsHandler, never()).updatePreActivationConfig(any(), any(), any(), any())
    }

    @Test
    fun `activate after activate anonymously - update pre activation settings`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(reportsHandler)
        impl.activate(config)
        verify(reportsHandler).updatePreActivationConfig(true, true, true, true)
    }

    @Test
    fun `activate anonymously after activate - update pre activation settings`() {
        impl.activate(config)
        clearInvocations(reportsHandler)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(reportsHandler, never()).updatePreActivationConfig(any(), any(), any(), any())
    }

    @Test
    fun `activate - build main reporter`() {
        impl.activate(config)
        verify(reporterFactory).buildOrUpdateMainReporter(config, publicLogger, configExtension)
        verify(appOpenWatcher).setReporter(mainReporter)
        assertThat(mainReporterApiConsumerProviderMockedConstructionRule.argumentInterceptor.flatArguments())
            .containsExactly(mainReporter)
        verify(sessionsTrackingManager).setReporter(mainReporter)
        verifyNoMoreInteractions(reporterFactory)
    }

    @Test
    fun `activate twice - build main reporter`() {
        impl.activate(config)
        clearInvocations(reporterFactory, appOpenWatcher, sessionsTrackingManager)
        impl.activate(config)
        verify(reporterFactory).buildOrUpdateMainReporter(config, publicLogger, configExtension)
        verifyNoInteractions(appOpenWatcher, sessionsTrackingManager)
    }

    @Test
    fun `activate anonymously - build main reporter`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(reporterFactory)
            .buildOrUpdateAnonymousMainReporter(anonymousConfig, publicOrAnonymousLogger, configExtension)
        verify(appOpenWatcher).setReporter(anonymousMainReporter)
        assertThat(mainReporterApiConsumerProviderMockedConstructionRule.argumentInterceptor.flatArguments())
            .containsExactly(anonymousMainReporter)
        verify(sessionsTrackingManager).setReporter(anonymousMainReporter)
        verifyNoMoreInteractions(reporterFactory)
    }

    @Test
    fun `activate anonymously twice - build main reporter`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(reporterFactory, appOpenWatcher, sessionsTrackingManager)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(reporterFactory)
            .buildOrUpdateAnonymousMainReporter(anonymousConfig, publicOrAnonymousLogger, configExtension)
        verifyNoInteractions(appOpenWatcher, sessionsTrackingManager)
    }

    @Test
    fun `activate after activate anonymously - build main reporter`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        clearInvocations(reporterFactory, appOpenWatcher, sessionsTrackingManager)
        impl.activate(config)
        verify(reporterFactory).buildOrUpdateMainReporter(config, publicLogger, configExtension)
        verifyNoInteractions(appOpenWatcher)
        verify(sessionsTrackingManager, never()).setReporter(any())
    }

    @Test
    fun `activate anonymously after activate - build main reporter`() {
        impl.activate(config)
        clearInvocations(reporterFactory, appOpenWatcher, sessionsTrackingManager)
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        verify(reporterFactory)
            .buildOrUpdateAnonymousMainReporter(anonymousConfig, publicOrAnonymousLogger, configExtension)
        verifyNoInteractions(appOpenWatcher, sessionsTrackingManager)
    }

    @Test
    fun `getMainReporterApiConsumerProvider before activate`() {
        assertThat(impl.mainReporterApiConsumerProvider).isNull()
    }

    @Test
    fun `occupied key rejects anonymous upgrade before client mutations and allows free retry`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        val originalProvider = impl.mainReporterApiConsumerProvider
        val collaborators = arrayOf(
            processConfiguration,
            reportsHandler,
            startupHelper,
            referrerHelper,
            clientPreferences,
            jvmCrashClientController,
            sessionsTrackingManager,
            appOpenWatcher,
            mainReporter,
            anonymousMainReporter
        )
        clearInvocations(reporterFactory, *collaborators)
        doThrow(ValidationException("Occupied key")).whenever(reporterFactory)
            .buildOrUpdateMainReporter(config, publicLogger, configExtension)

        assertThatThrownBy { impl.activate(config) }.isInstanceOf(ValidationException::class.java)

        verify(reporterFactory).buildOrUpdateMainReporter(config, publicLogger, configExtension)
        verifyNoInteractions(*collaborators)
        assertThat(impl.mainReporterApiConsumerProvider).isSameAs(originalProvider)
        assertThat(mainReporterApiConsumerProviderMockedConstructionRule.constructionMock.constructed()).hasSize(1)

        val freeApiKey = UUID.randomUUID().toString()
        loggerStorageMockedStaticRule.staticMock.on {
            LoggerStorage.getOrCreatePublicLogger(freeApiKey)
        }.thenReturn(publicLogger)
        loggerStorageMockedStaticRule.staticMock.on {
            LoggerStorage.getOrCreateMainPublicLogger(freeApiKey)
        }.thenReturn(publicLogger)
        val freeConfig = AppMetricaConfig.newConfigBuilder(freeApiKey).build()
        doReturn(anonymousMainReporter).whenever(reporterFactory)
            .buildOrUpdateMainReporter(freeConfig, publicLogger, configExtension)

        impl.activate(freeConfig)

        verify(reporterFactory).buildOrUpdateMainReporter(freeConfig, publicLogger, configExtension)
        verify(processConfiguration).update(freeConfig)
        verify(clientPreferences).saveAppMetricaConfig(freeConfig)
        assertThat(impl.mainReporterApiConsumerProvider).isSameAs(originalProvider)
        assertThat(mainReporterApiConsumerProviderMockedConstructionRule.constructionMock.constructed()).hasSize(1)
        verify(appOpenWatcher, never()).setReporter(any())
        verify(sessionsTrackingManager, never()).setReporter(any())
    }

    @Test
    fun `getMainReporterApiConsumerProvider after activate`() {
        impl.activate(config)
        assertThat(impl.mainReporterApiConsumerProvider)
            .isEqualTo(mainReporterApiConsumerProviderMockedConstructionRule.constructionMock.constructed().first())
        assertThat(mainReporterApiConsumerProviderMockedConstructionRule.argumentInterceptor.flatArguments())
            .containsExactly(mainReporter)
    }

    @Test
    fun `getMainReporterApiConsumerProvider after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        assertThat(impl.mainReporterApiConsumerProvider)
            .isEqualTo(mainReporterApiConsumerProviderMockedConstructionRule.constructionMock.constructed().first())
        assertThat(mainReporterApiConsumerProviderMockedConstructionRule.argumentInterceptor.flatArguments())
            .containsExactly(anonymousMainReporter)
    }

    @Test
    fun onStartupResult() {
        val bundle: Bundle = mock()
        val resultCode = 7
        impl.onReceiveResult(resultCode, bundle)
        verify(startupHelper).processResultFromResultReceiver(bundle)
    }

    @Test
    fun requestDeferredDeeplinkParameters() {
        val listener: DeferredDeeplinkParametersListener = mock()
        impl.requestDeferredDeeplinkParameters(listener)
        verify(referrerHelper).requestDeferredDeeplinkParameters(listener)
    }

    @Test
    fun requestDeferredDeeplink() {
        val listener: DeferredDeeplinkListener = mock()
        impl.requestDeferredDeeplink(listener)
        verify(referrerHelper).requestDeferredDeeplink(listener)
    }

    @Test
    fun activateReporter() {
        val reporterConfig: ReporterConfig = mock()
        impl.activateReporter(reporterConfig)
        verify(reporterFactory).activateReporter(reporterConfig)
    }

    @Test
    fun getReporter() {
        val reporter: IReporterExtended = mock()
        val reporterConfig: ReporterConfig = mock()
        whenever(reporterFactory.getOrCreateReporter(reporterConfig)).thenReturn(reporter)
        assertThat(impl.getReporter(reporterConfig)).isEqualTo(reporter)
    }

    @Test
    fun getDeviceId() {
        val deviceId = "device id"
        whenever(startupHelper.deviceId).thenReturn(deviceId)
        assertThat(impl.deviceId).isEqualTo(deviceId)
    }

    @Test
    fun getCachedAdvIdentifiers() {
        val cachedAdvIdentifierResult: AdvIdentifiersResult = mock()
        whenever(startupHelper.cachedAdvIdentifiers).thenReturn(cachedAdvIdentifierResult)
        assertThat(impl.cachedAdvIdentifiers).isEqualTo(cachedAdvIdentifierResult)
    }

    @Test
    fun getFeatures() {
        val features: FeaturesResult = mock()
        whenever(startupHelper.features).thenReturn(features)
        assertThat(impl.features).isEqualTo(features)
    }

    @Test
    fun getClids() {
        val clids = mapOf("a" to "b")
        whenever(startupHelper.clids).thenReturn(clids)
        assertThat(impl.clids).isEqualTo(clids)
    }

    @Test
    fun requestStartupParams() {
        val callback: StartupParamsCallback = mock()
        val params = listOf("first", "second")
        val clientClids = mapOf("first" to "second")
        whenever(processConfiguration.clientClids).thenReturn(clientClids)
        impl.requestStartupParams(callback, params)
        verify(startupHelper).requestStartupParams(callback, params, clientClids)
    }

    @Test
    fun `setLocation after activate`() {
        val location: Location = mock()
        impl.activate(config)
        impl.setLocation(location)
        verify(reporterFromConsumerProvider).setLocation(location)
    }

    @Test
    fun `setLocation after activate anonymously`() {
        val location: Location = mock()
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.setLocation(location)
        verify(reporterFromConsumerProvider).setLocation(location)
    }

    @Test
    fun `setLocationTracking after activation`() {
        impl.activate(config)
        impl.setLocationTracking(true)
        verify(reporterFromConsumerProvider).setLocationTracking(true)
    }

    @Test
    fun `setLocationTracking after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.setLocationTracking(true)
        verify(reporterFromConsumerProvider).setLocationTracking(true)
    }

    @Test
    fun `setAdvIdentifiersTracking after activation`() {
        impl.activate(config)
        impl.setAdvIdentifiersTracking(enabled = true, force = true)
        verify(reporterFromConsumerProvider).setAdvIdentifiersTracking(true, true)
    }

    @Test
    fun `setAdvIdentifiersTracking after anonymous activation`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.setAdvIdentifiersTracking(enabled = true, force = false)
        verify(reporterFromConsumerProvider).setAdvIdentifiersTracking(true, false)
    }

    @Test
    fun `setDataSendingEnabled after activate`() {
        impl.activate(config)
        impl.setDataSendingEnabled(true)
        verify(reporterFromConsumerProvider).setDataSendingEnabled(true)
    }

    @Test
    fun `setDataSendingEnabled after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.setDataSendingEnabled(true)
        verify(reporterFromConsumerProvider).setDataSendingEnabled(true)
    }

    @Test
    fun `putAppEnvironmentValue after activate`() {
        impl.activate(config)
        impl.putAppEnvironmentValue("key", "value")
        verify(reporterFromConsumerProvider).putAppEnvironmentValue("key", "value")
    }

    @Test
    fun `putAppEnvironmentValue after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.putAppEnvironmentValue("key", "value")
        verify(reporterFromConsumerProvider).putAppEnvironmentValue("key", "value")
    }

    @Test
    fun `clearAppEnvironment after activate`() {
        impl.activate(config)
        impl.clearAppEnvironment()
        verify(reporterFromConsumerProvider).clearAppEnvironment()
    }

    @Test
    fun `clearAppEnvironment after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.clearAppEnvironment()
        verify(reporterFromConsumerProvider).clearAppEnvironment()
    }

    @Test
    fun `putErrorEnvironmentValue after activate`() {
        impl.activate(config)
        impl.putErrorEnvironmentValue("key", "value")
        verify(reporterFromConsumerProvider).syncNativeErrorEnvironment()
    }

    @Test
    fun `putErrorEnvironmentValue after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.putErrorEnvironmentValue("key", "value")
        verify(reporterFromConsumerProvider).syncNativeErrorEnvironment()
    }

    @Test
    fun `clearErrorEnvironment after activate`() {
        impl.activate(config)
        impl.clearErrorEnvironment()
        verify(reporterFromConsumerProvider).syncNativeErrorEnvironment()
    }

    @Test
    fun `clearErrorEnvironment after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.clearErrorEnvironment()
        verify(reporterFromConsumerProvider).syncNativeErrorEnvironment()
    }

    @Test
    fun `setUserProfileId after activate`() {
        impl.activate(config)
        impl.setUserProfileID("profileId")
        verify(reporterFromConsumerProvider).setUserProfileID("profileId")
    }

    @Test
    fun `setUserProfileId after activate anonymously`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.setUserProfileID("profileId")
        verify(reporterFromConsumerProvider).setUserProfileID("profileId")
    }

    @Test
    fun `activate after activate anonymously - userProfileId is applied via setUserProfileID`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.activate(configWithProfileId)
        verify(mainReporter).setUserProfileID(profileId)
    }

    @Test
    fun `ordinary upgrade applies explicit profile before activation and does not restart reporter`() {
        listOf("", profileId).forEach { value ->
            val upgradeConfig = AppMetricaConfig.newConfigBuilder(apiKey).withUserProfileID(value).build()
            whenever(reporterFactory.buildOrUpdateMainReporter(upgradeConfig, publicLogger, configExtension))
                .thenReturn(mainReporter)
            val candidate = AppMetricaImpl(context, appmetricaCore)
            candidate.activateAnonymously(appMetricaLibraryAdapterConfig)
            clearInvocations(processConfiguration, mainReporter, startupHelper)
            candidate.activate(upgradeConfig)
            inOrder(processConfiguration, mainReporter, startupHelper) {
                verify(processConfiguration).update(upgradeConfig)
                verify(mainReporter).setUserProfileID(value)
                verify(mainReporter).onActivationUpdated()
                verify(startupHelper).refresh()
            }
            verify(mainReporter, never()).onActivated()
            clearInvocations(mainReporter, startupHelper)
            candidate.activate(upgradeConfig)
            verify(mainReporter, never()).onActivationUpdated()
            verify(startupHelper, never()).refresh()
        }
    }

    @Test
    fun `activate after activate anonymously - userProfileId is null - setUserProfileID is not called`() {
        impl.activateAnonymously(appMetricaLibraryAdapterConfig)
        impl.activate(config)
        verify(mainReporter, never()).setUserProfileID(any())
        verify(mainReporter).onActivationUpdated()
    }

    @Test
    fun `activate without prior anonymous activation - setUserProfileID is not called`() {
        impl.activate(configWithProfileId)
        verify(mainReporter, never()).setUserProfileID(any())
        verify(mainReporter, never()).onActivationUpdated()
    }

    @Test
    fun getReporterFactory() {
        assertThat(impl.reporterFactory).isEqualTo(reporterFactory)
    }
}
