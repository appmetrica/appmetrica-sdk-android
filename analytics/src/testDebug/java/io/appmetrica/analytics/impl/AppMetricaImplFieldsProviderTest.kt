package io.appmetrica.analytics.impl

import android.content.Context
import android.os.Handler
import io.appmetrica.analytics.coreapi.internal.executors.ICommonExecutor
import io.appmetrica.analytics.impl.client.ProcessConfiguration
import io.appmetrica.analytics.impl.db.preferences.PreferencesClientDbStorage
import io.appmetrica.analytics.impl.modules.ModuleStatusReporter
import io.appmetrica.analytics.impl.modules.ModulesSeeker
import io.appmetrica.analytics.impl.modules.client.ClientModulesInitializer
import io.appmetrica.analytics.impl.referrer.client.ReferrerHelper
import io.appmetrica.analytics.impl.startup.StartupHelper
import io.appmetrica.analytics.testutils.ClientServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

internal class AppMetricaImplFieldsProviderTest : CommonTest() {

    private val handler: Handler = mock()
    private val receiver: DataResultReceiver.Receiver = mock()
    private val processConfiguration: ProcessConfiguration = mock()
    private val reportsHandler: ReportsHandler = mock()
    private val commonExecutor: ICommonExecutor = mock()
    private val core: IAppMetricaCore = mock {
        on { defaultHandler } doReturn handler
        on { defaultExecutor } doReturn commonExecutor
    }
    private val startupHelper: StartupHelper = mock()
    private val preferences: PreferencesClientDbStorage = mock()
    private var context: Context = mock()

    @get:Rule
    val clientServiceLocatorRule = ClientServiceLocatorRule()

    @get:Rule
    val dataResultReceiverRule = constructionRule<DataResultReceiver>()

    @get:Rule
    val processConfigurationRule = constructionRule<ProcessConfiguration>()

    @get:Rule
    val reportsHandlerRule = constructionRule<ReportsHandler>()

    @get:Rule
    val startupHelperRule = constructionRule<StartupHelper>()

    @get:Rule
    val referrerHelperRule = constructionRule<ReferrerHelper>()

    @get:Rule
    val reporterFactoryRule = constructionRule<ReporterFactory>()

    @get:Rule
    val moduleStatusReporterRule = constructionRule<ModuleStatusReporter>()

    @get:Rule
    val modulesSeekerRule = constructionRule<ModulesSeeker>()

    @get:Rule
    val clientModulesInitializerRule = constructionRule<ClientModulesInitializer>()

    private val fieldsProvider by setUp { AppMetricaImplFieldsProvider() }

    @Test
    fun `creates client modules initializer with its dependencies`() {
        val initializer = fieldsProvider.createClientModulesInitializer(ClientServiceLocator.getInstance())

        assertThat(clientModulesInitializerRule.constructionMock.constructed()).containsExactly(initializer)
        assertThat(clientModulesInitializerRule.argumentInterceptor.flatArguments()).containsExactly(
            modulesSeekerRule.constructionMock.constructed().single(),
            clientServiceLocatorRule.modulesController,
            clientServiceLocatorRule.currentProcessDetector,
            fieldsProvider::createModuleStatusReporter
        )
    }

    @Test
    fun `client process components share the result receiver and process configuration`() {
        val clientProcessComponents = fieldsProvider.createClientProcessComponents(context, core, receiver)

        val dataResultReceiver = dataResultReceiverRule.constructionMock.constructed().single()
        val processConfiguration = processConfigurationRule.constructionMock.constructed().single()
        val reportsHandler = reportsHandlerRule.constructionMock.constructed().single()
        assertThat(dataResultReceiverRule.argumentInterceptor.flatArguments())
            .containsExactly(handler, receiver)
        assertThat(processConfigurationRule.argumentInterceptor.flatArguments())
            .containsExactly(context, dataResultReceiver)
        assertThat(reportsHandlerRule.argumentInterceptor.flatArguments())
            .containsExactly(processConfiguration, context, commonExecutor)
        assertThat(clientProcessComponents.processConfiguration).isSameAs(processConfiguration)
        assertThat(clientProcessComponents.reportsHandler).isSameAs(reportsHandler)
    }

    @Test
    fun createStartupHelper() {
        assertThat(fieldsProvider.createStartupHelper(context, reportsHandler, handler))
            .isEqualTo(startupHelperRule.constructionMock.constructed().first())
        assertThat(startupHelperRule.constructionMock.constructed()).hasSize(1)
        assertThat(startupHelperRule.argumentInterceptor.flatArguments())
            .containsExactly(reportsHandler, ClientServiceLocator.getInstance().getStartupParams(context), handler)
    }

    @Test
    fun createReferrerHelper() {
        assertThat(fieldsProvider.createReferrerHelper(reportsHandler, preferences, handler))
            .isEqualTo(referrerHelperRule.constructionMock.constructed().first())
        assertThat(referrerHelperRule.constructionMock.constructed()).hasSize(1)
        assertThat(referrerHelperRule.argumentInterceptor.flatArguments())
            .containsExactly(reportsHandler, preferences, handler)
    }

    @Test
    fun createReporterFactory() {
        val reporterFactory = fieldsProvider.createReporterFactory(
            context,
            processConfiguration,
            reportsHandler,
            handler,
            startupHelper
        )
        assertThat(reporterFactory).isEqualTo(reporterFactoryRule.constructionMock.constructed().first())
        assertThat(reporterFactoryRule.constructionMock.constructed()).hasSize(1)
        assertThat(reporterFactoryRule.argumentInterceptor.flatArguments())
            .containsExactly(
                context,
                processConfiguration,
                reportsHandler,
                handler,
                startupHelper
            )
    }

    @Test
    fun createModuleStatusReporter() {
        val moduleStatusReporter = fieldsProvider.createModuleStatusReporter(context)
        assertThat(moduleStatusReporter).isEqualTo(moduleStatusReporterRule.constructionMock.constructed().first())
        assertThat(moduleStatusReporterRule.constructionMock.constructed()).hasSize(1)
        val arguments = moduleStatusReporterRule.argumentInterceptor.flatArguments()
        assertThat(arguments.first()).isSameAs(
            ClientServiceLocator.getInstance().clientExecutorProvider.defaultExecutor
        )
        assertThat(arguments)
            .contains(
                ClientServiceLocator.getInstance().getPreferencesClientDbStorage(context),
                "client_modules"
            )
    }
}
