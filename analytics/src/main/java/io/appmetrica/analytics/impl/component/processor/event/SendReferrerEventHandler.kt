package io.appmetrica.analytics.impl.component.processor.event

import io.appmetrica.analytics.impl.CoreServiceEvent
import io.appmetrica.analytics.impl.GlobalServiceLocator
import io.appmetrica.analytics.impl.InternalEvents
import io.appmetrica.analytics.impl.component.ComponentUnit
import io.appmetrica.analytics.impl.referrer.service.ReferrerResult
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger
import java.util.concurrent.Executor

internal class SendReferrerEventHandler(
    component: ComponentUnit,
    private val resultExecutor: Executor,
) : ReportComponentHandler(component) {
    private val tag = "[SendReferrerEventHandler]"

    private var requestInProgress = false

    override fun process(serviceEvent: CoreServiceEvent): Boolean {
        if (component.vitalComponentDataProvider.referrerHandled || requestInProgress) return false

        requestInProgress = true
        try {
            GlobalServiceLocator.getInstance().getReferrerManager().requestReferrer(resultExecutor, ::onResult)
        } catch (e: Throwable) {
            requestInProgress = false
            DebugLogger.error(tag, e, "Failed to request referrer")
        }
        return false
    }

    private fun onResult(result: ReferrerResult) {
        try {
            DebugLogger.info(tag, "Received referrer result: $result")

            val referrer = result.referrerInfo
            if (referrer == null) {
                DebugLogger.info(tag, "Skip sending referrer: no referrer in the result")
                return
            }
            if (component.vitalComponentDataProvider.referrerHandled) {
                DebugLogger.info(tag, "Skip sending referrer: already handled")
                return
            }

            val referrerEvent = CoreServiceEvent().apply {
                type = InternalEvents.EVENT_TYPE_SEND_REFERRER.typeId
                valueBytes = referrer.toProto()
            }
            component.handleReport(referrerEvent)
            component.vitalComponentDataProvider.referrerHandled = true
        } catch (e: Throwable) {
            DebugLogger.error(tag, e, "Failed to send referrer")
        } finally {
            requestInProgress = false
        }
    }
}
