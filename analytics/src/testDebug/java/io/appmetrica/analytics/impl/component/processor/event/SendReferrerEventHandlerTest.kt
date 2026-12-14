package io.appmetrica.analytics.impl.component.processor.event

import io.appmetrica.analytics.impl.CoreServiceEvent
import io.appmetrica.analytics.impl.GlobalServiceLocator
import io.appmetrica.analytics.impl.InternalEvents
import io.appmetrica.analytics.impl.component.ComponentUnit
import io.appmetrica.analytics.impl.component.processor.factory.ReportingHandlerProvider
import io.appmetrica.analytics.impl.db.VitalComponentDataProvider
import io.appmetrica.analytics.impl.referrer.common.ReferrerInfo
import io.appmetrica.analytics.impl.referrer.service.ReferrerListener
import io.appmetrica.analytics.impl.referrer.service.ReferrerManager
import io.appmetrica.analytics.impl.referrer.service.ReferrerResult
import io.appmetrica.analytics.testutils.GlobalServiceLocatorRule
import io.appmetrica.gradle.testutils.CommonTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.concurrent.Executor

internal class SendReferrerEventHandlerTest : CommonTest() {
    @get:Rule
    val globalServiceLocatorRule: GlobalServiceLocatorRule = GlobalServiceLocatorRule()

    private val vitalComponentDataProvider: VitalComponentDataProvider = mock()
    private val mComponentUnit: ComponentUnit = mock {
        on { vitalComponentDataProvider } doReturn vitalComponentDataProvider
    }
    private val serviceEvent: CoreServiceEvent = mock()
    private val resultExecutor: Executor = mock()

    private val referrerManager: ReferrerManager by setUp { GlobalServiceLocator.getInstance().getReferrerManager() }

    private val sendReferrerEventHandler by setUp { SendReferrerEventHandler(mComponentUnit, resultExecutor) }

    @Test
    fun `process returns false`() {
        assertThat(sendReferrerEventHandler.process(serviceEvent)).isFalse()
    }

    @Test
    fun `process does not request referrer when already handled`() {
        whenever(vitalComponentDataProvider.referrerHandled).doReturn(true)
        sendReferrerEventHandler.process(serviceEvent)
        verify(referrerManager, never()).requestReferrer(any(), any())
    }

    @Test
    fun `process requests referrer when not handled yet`() {
        whenever(vitalComponentDataProvider.referrerHandled).doReturn(false)
        sendReferrerEventHandler.process(serviceEvent)
        verify(referrerManager).requestReferrer(eq(resultExecutor), any())
    }

    @Test
    fun `reporting handler provider posts referrer results to the report executor`() {
        whenever(mComponentUnit.componentId).doReturn(mock())
        whenever(mComponentUnit.context).doReturn(globalServiceLocatorRule.context)
        val handler = ReportingHandlerProvider(mComponentUnit).sendReferrerEventHandler
        val executorCaptor = argumentCaptor<Executor>()
        val task: Runnable = mock()

        handler.process(serviceEvent)
        verify(referrerManager).requestReferrer(executorCaptor.capture(), any())
        executorCaptor.firstValue.execute(task)

        verify(globalServiceLocatorRule.reportRunnableExecutor).post(task)
    }

    @Test
    fun `repeated start waits for the pending request`() {
        sendReferrerEventHandler.process(serviceEvent)
        sendReferrerEventHandler.process(serviceEvent)

        verify(referrerManager).requestReferrer(eq(resultExecutor), any())
    }

    @Test
    fun `repeated start retries after requesting referrer throws an error`() {
        doThrow(LinkageError("Test error")).doNothing()
            .whenever(referrerManager).requestReferrer(eq(resultExecutor), any())

        assertThat(sendReferrerEventHandler.process(serviceEvent)).isFalse()
        sendReferrerEventHandler.process(serviceEvent)

        verify(referrerManager, times(2)).requestReferrer(eq(resultExecutor), any())
    }

    private fun sendReferrer(result: ReferrerResult) {
        val listenerCaptor = argumentCaptor<ReferrerListener>()
        verify(referrerManager).requestReferrer(eq(resultExecutor), listenerCaptor.capture())
        listenerCaptor.firstValue.onResult(result)
    }

    @Test
    fun `empty result skips sending and allows another request`() {
        whenever(vitalComponentDataProvider.referrerHandled).doReturn(false)

        sendReferrerEventHandler.process(serviceEvent)

        val result: ReferrerResult = mock {
            on { this.referrerInfo } doReturn null
        }
        sendReferrer(result)

        verify(mComponentUnit, never()).handleReport(any())
        verify(vitalComponentDataProvider, never()).referrerHandled = true
        sendReferrerEventHandler.process(serviceEvent)
        verify(referrerManager, times(2)).requestReferrer(eq(resultExecutor), any())
    }

    @Test
    fun `onResult does not handle serviceEvent when referrer already sent`() {
        whenever(vitalComponentDataProvider.referrerHandled).doReturn(false)

        sendReferrerEventHandler.process(serviceEvent)

        whenever(vitalComponentDataProvider.referrerHandled).doReturn(true)

        val result: ReferrerResult = mock {
            on { this.referrerInfo } doReturn mock()
        }
        sendReferrer(result)

        verify(mComponentUnit, never()).handleReport(any())
        verify(vitalComponentDataProvider, never()).referrerHandled = true
    }

    @Test
    fun `onResult handles serviceEvent and marks referrer as handled`() {
        whenever(vitalComponentDataProvider.referrerHandled).doReturn(false)

        sendReferrerEventHandler.process(serviceEvent)

        val payload = byteArrayOf(1, 2, 3)
        val referrerInfo: ReferrerInfo = mock {
            on { toProto() } doReturn payload
        }
        val result: ReferrerResult = mock {
            on { this.referrerInfo } doReturn referrerInfo
        }
        sendReferrer(result)

        val reportCaptor = argumentCaptor<CoreServiceEvent>()
        verify(mComponentUnit).handleReport(reportCaptor.capture())

        val serviceEvent = reportCaptor.firstValue
        assertThat(serviceEvent.type).isEqualTo(InternalEvents.EVENT_TYPE_SEND_REFERRER.typeId)
        assertThat(serviceEvent.valueBytes).isEqualTo(payload)

        verify(vitalComponentDataProvider).referrerHandled = true
    }

    @Test
    fun `onResult does not mark referrer as handled when handleReport throws exception`() {
        whenever(vitalComponentDataProvider.referrerHandled).doReturn(false)
        doThrow(RuntimeException("Test exception")).whenever(mComponentUnit).handleReport(any())

        sendReferrerEventHandler.process(serviceEvent)

        val result: ReferrerResult = mock {
            on { this.referrerInfo } doReturn mock()
        }
        sendReferrer(result)

        verify(vitalComponentDataProvider, never()).referrerHandled = true
        sendReferrerEventHandler.process(serviceEvent)
        verify(referrerManager, times(2)).requestReferrer(eq(resultExecutor), any())
    }
}
