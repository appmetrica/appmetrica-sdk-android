package io.appmetrica.analytics.impl.referrer.service.provider

import android.content.Context
import io.appmetrica.analytics.coreutils.internal.services.SafePackageManager
import io.appmetrica.analytics.impl.GlobalServiceLocator
import io.appmetrica.analytics.impl.referrer.service.cache.CachedReferrerProvider
import io.appmetrica.analytics.impl.referrer.service.cache.VitalReferrerCache
import io.appmetrica.analytics.impl.referrer.service.provider.google.GoogleReferrerProvider
import io.appmetrica.analytics.impl.referrer.service.provider.huawei.HuaweiReferrerProvider
import io.appmetrica.analytics.impl.referrer.service.provider.rustore.RuStoreReferrerProvider
import io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.XiaomiReferrerPackages
import io.appmetrica.analytics.impl.referrer.service.provider.xiaomi.XiaomiReferrerProvider

internal class ReferrerProviderFactory(
    private val packageManager: SafePackageManager = SafePackageManager(),
) {
    fun create(context: Context): ReferrerProvider {
        val globalServiceLocator = GlobalServiceLocator.getInstance()
        val executor = globalServiceLocator.serviceExecutorProvider.supportIOExecutor
        val vitalCommonDataProvider = globalServiceLocator.vitalDataProviderStorage.commonDataProvider

        val packageInstaller = packageManager.getInstallerPackageName(context)
        val provider = when {
            packageInstaller == "com.android.vending" -> GoogleReferrerProvider(context, executor)
            packageInstaller == "com.huawei.appmarket" -> HuaweiReferrerProvider(context)
            packageInstaller == "ru.vk.store" -> RuStoreReferrerProvider(context)
            XiaomiReferrerPackages.isSupportedInstaller(packageInstaller) ->
                XiaomiReferrerProvider(context, packageManager, packageInstaller)
            else -> NotSupportedPackageInstallerReferrerProvider(packageInstaller)
        }

        val vitalCachedProvider = CachedReferrerProvider(provider, VitalReferrerCache(vitalCommonDataProvider))
        val safeProvider = SafeReferrerProvider(vitalCachedProvider)
        val executorProvider = ExecutorReferrerProvider(safeProvider, executor)

        return executorProvider
    }
}
