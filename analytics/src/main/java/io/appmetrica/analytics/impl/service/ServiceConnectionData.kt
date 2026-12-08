package io.appmetrica.analytics.impl.service

import android.net.Uri

internal data class ServiceConnectionData @JvmOverloads constructor(
    val action: String?,
    val uri: Uri?,
    val screenSizeJson: String? = null,
)
