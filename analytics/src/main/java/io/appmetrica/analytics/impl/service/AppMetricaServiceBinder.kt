package io.appmetrica.analytics.impl.service

import android.os.Bundle
import io.appmetrica.analytics.impl.AppMetricaServiceDataReceiver
import io.appmetrica.analytics.internal.IAppMetricaService

internal class AppMetricaServiceBinder(
    private val dataReceiver: AppMetricaServiceDataReceiver
) : IAppMetricaService.Stub() {

    override fun resumeUserSession(data: Bundle) {
        dataReceiver.resumeUserSession(data)
    }

    override fun pauseUserSession(data: Bundle) {
        dataReceiver.pauseUserSession(data)
    }

    override fun reportData(type: Int, data: Bundle) {
        dataReceiver.reportData(type, data)
    }
}
