package io.appmetrica.analytics.impl

import android.net.Uri
import android.os.Bundle
import io.appmetrica.analytics.coreapi.internal.executors.ICommonExecutor
import io.appmetrica.analytics.impl.service.AppMetricaConnectionConstants.ACTION_CLIENT_CONNECTION
import io.appmetrica.analytics.impl.service.AppMetricaConnectionConstants.EXTRA_SCREEN_SIZE
import io.appmetrica.analytics.impl.service.ServiceConnectionData
import io.appmetrica.gradle.testutils.CommonTest
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

internal class AppMetricaServiceCoreExecutionDispatcherSpecialCasesTest : CommonTest() {

    private val executor: ICommonExecutor = mock()
    private val appMetricaServiceCore: AppMetricaServiceCore = mock()
    private val runnableCaptor = argumentCaptor<Runnable>()

    private val appMetricaCoreExecutionDispatcher: AppMetricaServiceCoreExecutionDispatcher by setUp {
        AppMetricaServiceCoreExecutionDispatcher(executor, appMetricaServiceCore)
    }

    @Test
    fun `bind decodes screen size from extras on the executor`() {
        val uri: Uri = mock()
        val extras: Bundle = mock()
        val screenSize = """{"width": 100}"""
        whenever(extras.getString(EXTRA_SCREEN_SIZE)).thenReturn(screenSize)

        appMetricaCoreExecutionDispatcher.onBind(ACTION_CLIENT_CONNECTION, uri, extras)

        verifyNoInteractions(extras, appMetricaServiceCore)
        verify(executor).post(runnableCaptor.capture())
        runnableCaptor.firstValue.run()
        verify(appMetricaServiceCore).onBind(ServiceConnectionData(ACTION_CLIENT_CONNECTION, uri, screenSize))
    }

    @Test
    fun `bind reaches the service core when screen size cannot be read`() {
        val uri: Uri = mock()
        val extras: Bundle = mock()
        whenever(extras.getString(EXTRA_SCREEN_SIZE)).thenThrow(AssertionError())

        appMetricaCoreExecutionDispatcher.onBind(ACTION_CLIENT_CONNECTION, uri, extras)

        verify(executor).post(runnableCaptor.capture())
        runnableCaptor.firstValue.run()
        verify(appMetricaServiceCore).onBind(ServiceConnectionData(ACTION_CLIENT_CONNECTION, uri))
    }

    @Test
    fun onCreateNotDestroyed() {
        appMetricaCoreExecutionDispatcher.onCreate()
        verify(executor).post(runnableCaptor.capture())
        runnableCaptor.firstValue.run()
        verify(appMetricaServiceCore).onCreate()
        verify(appMetricaServiceCore).onCreate()
    }

    @Test
    fun onCreateDestroyed() {
        appMetricaCoreExecutionDispatcher.onDestroy()
        clearInvocations(appMetricaServiceCore)
        appMetricaCoreExecutionDispatcher.onCreate()
        verify(executor).post(runnableCaptor.capture())
        runnableCaptor.firstValue.run()
        verify(appMetricaServiceCore).onCreate()
    }

    @Test
    fun onCreateDestroyedWhenExecuting() {
        appMetricaCoreExecutionDispatcher.onCreate()
        verify(executor).post(runnableCaptor.capture())
        appMetricaCoreExecutionDispatcher.onDestroy()
        runnableCaptor.firstValue.run()
        verify(appMetricaServiceCore, Mockito.never()).onCreate()
    }

    @Test
    fun onDestroy() {
        appMetricaCoreExecutionDispatcher.onDestroy()
        val inOrder = Mockito.inOrder(executor, appMetricaServiceCore)
        inOrder.verify(executor).removeAll()
        inOrder.verify(appMetricaServiceCore).onDestroy()
    }
}
