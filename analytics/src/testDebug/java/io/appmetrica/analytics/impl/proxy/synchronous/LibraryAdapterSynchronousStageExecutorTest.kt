package io.appmetrica.analytics.impl.proxy.synchronous

import android.content.Context
import io.appmetrica.analytics.AppMetricaLibraryAdapterConfig
import io.appmetrica.analytics.impl.ClientServiceLocator
import io.appmetrica.analytics.testutils.ClientServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions

internal class LibraryAdapterSynchronousStageExecutorTest : CommonTest() {

    private val context: Context = mock()

    @get:Rule
    val clientServiceLocatorRule = ClientServiceLocatorRule()

    private val synchronousStageExecutor: LibraryAdapterSynchronousStageExecutor by setUp {
        LibraryAdapterSynchronousStageExecutor()
    }

    @Test
    fun activate() {
        synchronousStageExecutor.activate(context)
        inOrder(
            ClientServiceLocator.getInstance().contextAppearedListener,
            ClientServiceLocator.getInstance().anonymousClientActivator
        ) {
            verify(ClientServiceLocator.getInstance().contextAppearedListener).onProbablyAppeared(context)
            verify(ClientServiceLocator.getInstance().anonymousClientActivator).activate(context)
        }
    }

    @Test
    fun `activate with configuration passes it to the activator`() {
        val config: AppMetricaLibraryAdapterConfig = mock()
        val locator = ClientServiceLocator.getInstance()

        synchronousStageExecutor.activate(context, config)

        inOrder(locator.contextAppearedListener, locator.anonymousClientActivator) {
            verify(locator.contextAppearedListener).onProbablyAppeared(context)
            verify(locator.anonymousClientActivator).activate(context, config)
        }
    }

    @Test
    fun setAdvIdentifiersTracking() {
        synchronousStageExecutor.setAdvIdentifiersTracking(true)
        verifyNoInteractions(ClientServiceLocator.getInstance())
    }

    @Test
    fun reportEvent() {
        synchronousStageExecutor.reportEvent("sender", "event", "payload")
        verifyNoInteractions(ClientServiceLocator.getInstance())
    }

    @Test
    fun subscribeForAutoCollectedData() {
        synchronousStageExecutor.subscribeForAutoCollectedData(context, "apiKey")
        inOrder(
            ClientServiceLocator.getInstance().contextAppearedListener,
            ClientServiceLocator.getInstance().anonymousClientActivator
        ) {
            verify(ClientServiceLocator.getInstance().contextAppearedListener).onProbablyAppeared(context)
            verify(ClientServiceLocator.getInstance().anonymousClientActivator).activateDelayed(context)
        }
    }
}
