package io.appmetrica.analytics.impl.service

import android.app.Service.START_NOT_STICKY
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import io.appmetrica.analytics.impl.AppMetricaServiceCoreExecutionDispatcher
import io.appmetrica.analytics.impl.AppMetricaServiceCoreImpl
import io.appmetrica.analytics.impl.GlobalServiceLocator
import io.appmetrica.analytics.impl.SelfProcessReporter
import io.appmetrica.analytics.logger.appmetrica.internal.PublicLogger
import io.appmetrica.analytics.testutils.GlobalServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import io.appmetrica.gradle.testutils.rules.MockedStaticRule.Companion.staticRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

internal class AppMetricaServiceProxyTest : CommonTest() {

    private val context: Context = mock()
    private val serviceCallback: AppMetricaServiceCallback = mock()

    @get:Rule
    val globalServiceLocatorRule = GlobalServiceLocatorRule()

    @get:Rule
    val publicLoggerStaticRule = staticRule<PublicLogger>()

    @get:Rule
    val appmetricaServiceCoreImplRule = constructionRule<AppMetricaServiceCoreImpl>()
    private val appMetricaServiceCoreImpl by appmetricaServiceCoreImplRule

    @get:Rule
    val appMetricaServiceCoreExecutionDispatcherRule = constructionRule<AppMetricaServiceCoreExecutionDispatcher>()
    private val appMetricaServiceCoreDispatcher by appMetricaServiceCoreExecutionDispatcherRule

    @get:Rule
    val appMetricaServiceDataReporterRule = constructionRule<AppMetricaServiceDataReporter>()

    @get:Rule
    val appMetricaServiceBinderRule = constructionRule<AppMetricaServiceBinder>()

    @get:Rule
    val selfProcessReporterRule = constructionRule<SelfProcessReporter>()

    private val uri: Uri = mock()
    private val intent: Intent = mock {
        on { data } doReturn uri
    }

    private val serviceProxy by setUp {
        AppMetricaServiceProxy(context, serviceCallback).apply { reset() }
    }

    @Before
    fun setUp() {
        serviceProxy.reset()
    }

    @Test
    fun `onCreate init public logger`() {
        serviceProxy.onCreate()
        serviceProxy.onCreate()
        publicLoggerStaticRule.staticMock.verify({ PublicLogger.init(context) }, times(2))
    }

    @Test
    fun `onCreate init core`() {
        serviceProxy.onCreate()
        serviceProxy.onCreate()
        assertThat(appmetricaServiceCoreImplRule.constructionMock.constructed()).hasSize(1)
        assertThat(appmetricaServiceCoreImplRule.argumentInterceptor.flatArguments())
            .containsExactly(context, serviceCallback)
        assertThat(appMetricaServiceCoreExecutionDispatcherRule.constructionMock.constructed()).hasSize(1)
        assertThat(appMetricaServiceCoreExecutionDispatcherRule.argumentInterceptor.flatArguments())
            .containsExactly(appMetricaServiceCoreImpl)
        verify(appMetricaServiceCoreDispatcher, times(2)).onCreate()
    }

    @Test
    fun `onCreate register data reporter`() {
        serviceProxy.onCreate()
        serviceProxy.onCreate()
        verify(GlobalServiceLocator.getInstance().serviceDataReporterHolder)
            .registerServiceDataReporter(
                AppMetricaServiceDataReporter.TYPE_CORE,
                appMetricaServiceDataReporterRule.constructionMock.constructed().first()
            )
        assertThat(appMetricaServiceDataReporterRule.constructionMock.constructed()).hasSize(1)
        assertThat(appMetricaServiceDataReporterRule.argumentInterceptor.flatArguments())
            .containsExactly(appmetricaServiceCoreImplRule.constructionMock.constructed().first())
    }

    @Test
    fun `proxy recreation`() {
        serviceProxy.onCreate()
        val oneMoreProxy = AppMetricaServiceProxy(context, serviceCallback)
        oneMoreProxy.onCreate()

        verify(GlobalServiceLocator.getInstance().serviceDataReporterHolder)
            .registerServiceDataReporter(
                AppMetricaServiceDataReporter.TYPE_CORE,
                appMetricaServiceDataReporterRule.constructionMock.constructed().first()
            )
        assertThat(appMetricaServiceDataReporterRule.constructionMock.constructed()).hasSize(1)
        assertThat(appMetricaServiceDataReporterRule.argumentInterceptor.flatArguments())
            .containsExactly(appmetricaServiceCoreImplRule.constructionMock.constructed().first())
    }

    @Test
    fun `onCreate init core binder`() {
        serviceProxy.onCreate()
        assertThat(appMetricaServiceBinderRule.constructionMock.constructed()).hasSize(1)
        assertThat(appMetricaServiceBinderRule.argumentInterceptor.flatArguments())
            .containsExactly(appMetricaServiceCoreExecutionDispatcherRule.constructionMock.constructed().first())
    }

    @Test
    fun `onCreate init self process reporter`() {
        serviceProxy.onCreate()
        assertThat(selfProcessReporterRule.constructionMock.constructed()).hasSize(1)
        assertThat(selfProcessReporterRule.argumentInterceptor.flatArguments())
            .containsExactly(appMetricaServiceCoreExecutionDispatcherRule.constructionMock.constructed().first())

        verify(GlobalServiceLocator.getInstance())
            .initSelfDiagnosticReporterStorage(selfProcessReporterRule.constructionMock.constructed().first())
    }

    @Test
    fun onStart() {
        serviceProxy.onCreate()
        serviceProxy.onStart(intent, 0)
        verify(appMetricaServiceCoreDispatcher).onStart(intent, 0)
    }

    @Test
    fun onStartCommand() {
        serviceProxy.onCreate()
        assertThat(serviceProxy.onStartCommand(intent, 0, 0)).isEqualTo(START_NOT_STICKY)
        verify(appMetricaServiceCoreDispatcher).onStartCommand(intent, 0, 0)
    }

    @Test
    fun `bind with another action returns the core binder without reading extras`() {
        val action = "other"
        whenever(intent.action).thenReturn(action)
        serviceProxy.onCreate()

        assertThat(serviceProxy.onBind(intent))
            .isSameAs(appMetricaServiceBinderRule.constructionMock.constructed().single())
        verify(appMetricaServiceCoreDispatcher).onBind(action, uri, null)
        verify(intent, never()).extras
    }

    @Test
    fun `client bind forwards the extras snapshot and returns the core binder`() {
        val action = AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION
        val extras: Bundle = mock()
        whenever(intent.action).thenReturn(action)
        whenever(intent.extras).thenReturn(extras)
        serviceProxy.onCreate()

        assertThat(serviceProxy.onBind(intent))
            .isSameAs(appMetricaServiceBinderRule.constructionMock.constructed().single())
        verify(appMetricaServiceCoreDispatcher).onBind(action, uri, extras)
    }

    @Test
    fun `client bind without extras returns the core binder`() {
        val action = AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION
        whenever(intent.action).thenReturn(action)
        serviceProxy.onCreate()

        assertThat(serviceProxy.onBind(intent))
            .isSameAs(appMetricaServiceBinderRule.constructionMock.constructed().single())
        verify(appMetricaServiceCoreDispatcher).onBind(action, uri, null)
        verify(intent).extras
    }

    @Test
    fun `wake lock bind returns the wake lock binder without reading extras`() {
        val action = AppMetricaConnectionConstants.ACTION_SERVICE_WAKELOCK
        whenever(intent.action).thenReturn(action)
        serviceProxy.onCreate()

        assertThat(serviceProxy.onBind(intent)).isInstanceOf(WakeLockBinder::class.java)
        verify(appMetricaServiceCoreDispatcher).onBind(action, uri, null)
        verify(intent, never()).extras
    }

    @Test
    fun `client bind returns the binder when extras cannot be copied`() {
        val action = AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION
        whenever(intent.action).thenReturn(action)
        whenever(intent.extras).thenThrow(AssertionError())
        serviceProxy.onCreate()

        assertThat(serviceProxy.onBind(intent))
            .isSameAs(appMetricaServiceBinderRule.constructionMock.constructed().single())
        verify(appMetricaServiceCoreDispatcher).onBind(action, uri, null)
    }

    @Test
    fun onRebind() {
        serviceProxy.onCreate()
        serviceProxy.onRebind(intent)
        verify(appMetricaServiceCoreDispatcher).onRebind(null, uri, null)
    }

    @Test
    fun `client rebind forwards the extras snapshot to the dispatcher`() {
        val action = AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION
        val extras: Bundle = mock()
        whenever(intent.action).thenReturn(action)
        whenever(intent.extras).thenReturn(extras)
        serviceProxy.onCreate()

        serviceProxy.onRebind(intent)

        verify(appMetricaServiceCoreDispatcher).onRebind(action, uri, extras)
    }

    @Test
    fun `onUnbind for wakelock action`() {
        val action = AppMetricaConnectionConstants.ACTION_SERVICE_WAKELOCK
        whenever(intent.action).thenReturn(action)
        serviceProxy.onCreate()
        assertThat(serviceProxy.onUnbind(intent)).isFalse()
        verify(appMetricaServiceCoreDispatcher).onUnbind(action, uri)
    }

    @Test
    fun `onUnbind for client connect action`() {
        val action = AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION
        whenever(intent.action).thenReturn(action)
        serviceProxy.onCreate()
        assertThat(serviceProxy.onUnbind(intent)).isFalse()
        verify(appMetricaServiceCoreDispatcher).onUnbind(action, uri)
        verify(intent, never()).extras
    }

    @Test
    fun `onUnbind for other action`() {
        val action = "other"
        whenever(intent.action).thenReturn(action)
        serviceProxy.onCreate()
        assertThat(serviceProxy.onUnbind(intent)).isFalse()
        verify(appMetricaServiceCoreDispatcher).onUnbind(action, uri)
    }

    @Test
    fun `onUnbind for null data intent`() {
        whenever(intent.data).thenReturn(null)
        serviceProxy.onCreate()
        assertThat(serviceProxy.onUnbind(intent)).isTrue()
        verify(appMetricaServiceCoreDispatcher).onUnbind(null, null)
    }

    @Test
    fun onDestroy() {
        serviceProxy.onCreate()
        serviceProxy.onDestroy()
        verify(appMetricaServiceCoreDispatcher).onDestroy()
    }

    @Test
    fun onConfigurationChanged() {
        val configuration: Configuration = mock()
        serviceProxy.onCreate()
        serviceProxy.onConfigurationChanged(configuration)
        verify(appMetricaServiceCoreDispatcher).onConfigurationChanged(configuration)
    }
}
