package io.appmetrica.analytics.impl

import io.appmetrica.analytics.impl.client.ProcessConfiguration

internal class ClientProcessComponents(
    val processConfiguration: ProcessConfiguration,
    val reportsHandler: ReportsHandler
)
