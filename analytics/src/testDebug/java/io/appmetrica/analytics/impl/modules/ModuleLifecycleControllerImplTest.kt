package io.appmetrica.analytics.impl.modules

import io.appmetrica.analytics.impl.AppMetricaServiceLifecycle
import io.appmetrica.analytics.impl.service.ServiceConnectionData
import io.appmetrica.analytics.modulesapi.internal.service.ModuleServiceLifecycleObserver
import io.appmetrica.gradle.testutils.CommonTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions

internal class ModuleLifecycleControllerImplTest : CommonTest() {

    private val serviceLifecycle = mock<AppMetricaServiceLifecycle>()
    private val moduleLifecycleObserver = mock<ModuleServiceLifecycleObserver>()
    private val connection = ServiceConnectionData(null, null)

    private val serviceLifecycleObserverCaptor = argumentCaptor<AppMetricaServiceLifecycle.LifecycleObserver>()

    private val moduleLifecycleControllerImpl = ModuleServiceLifecycleControllerImpl(serviceLifecycle)

    @Test
    fun registerOnFirstClientConnectedObserver() {
        moduleLifecycleControllerImpl.registerObserver(moduleLifecycleObserver)
        verifyNoMoreInteractions(moduleLifecycleObserver)
        verify(serviceLifecycle).addFirstClientConnectObserver(serviceLifecycleObserverCaptor.capture())
        assertThat(serviceLifecycleObserverCaptor.allValues.size).isEqualTo(1)
        serviceLifecycleObserverCaptor.firstValue.onEvent(connection)
        verify(moduleLifecycleObserver).onFirstClientConnected()
    }

    @Test
    fun registerOnAllClientsDisconnectedObserver() {
        moduleLifecycleControllerImpl.registerObserver(moduleLifecycleObserver)
        verifyNoMoreInteractions(moduleLifecycleObserver)
        verify(serviceLifecycle).addAllClientDisconnectedObserver(serviceLifecycleObserverCaptor.capture())
        assertThat(serviceLifecycleObserverCaptor.allValues.size).isEqualTo(1)
        serviceLifecycleObserverCaptor.firstValue.onEvent(connection)
        verify(moduleLifecycleObserver).onAllClientsDisconnected()
    }
}
