package io.appmetrica.analytics.impl.referrer.service.provider.xiaomi

import android.content.Context
import io.appmetrica.analytics.coreutils.internal.services.SafePackageManager
import io.appmetrica.analytics.impl.referrer.service.ReferrerListener
import io.appmetrica.analytics.impl.referrer.service.provider.ReferrerProvider
import io.appmetrica.analytics.logger.appmetrica.internal.DebugLogger

internal class XiaomiReferrerProvider(
    private val context: Context,
    private val packageManager: SafePackageManager = SafePackageManager(),
    private val installerPackageName: String?,
) : ReferrerProvider {

    private val tag = "[XiaomiReferrerProvider]"

    override val referrerName: String = "xiaomi"

    override fun requestReferrer(listener: ReferrerListener) {
        DebugLogger.info(tag, "Try to get $referrerName referrer")
        XiaomiReferrerService(
            context,
            packageManager,
            installerPackageName,
        ).requestReferrer(listener)
    }
}
