package io.appmetrica.analytics.impl.referrer.service.provider.xiaomi

/**
 * Ordered installer / store packages for the Xiaomi install-referrer contract
 * (one AIDL action / service; multiple possible host packages).
 *
 * Why two packages:
 * - [MIPICKS_PACKAGE] (`com.xiaomi.mipicks`) — primary GetApps host from Xiaomi
 *   `homereferrer` AAR / docs (min version [MIN_MIPICKS_VERSION_CODE]).
 * - [DISCOVER_PACKAGE] (`com.xiaomi.discover`) — same IPC on RU/global HyperOS when
 *   mipicks is missing, disabled, or bind fails (confirmed device evidence).
 *
 * First host: [orderedCandidates] prefers the actual installer package when it is
 * one of the candidates, then the remaining packages in seed order below
 * (mipicks → discover). Next host only on bind/resolve/IPC failure.
 */
internal object XiaomiReferrerPackages {

    const val MIPICKS_PACKAGE = "com.xiaomi.mipicks"
    const val DISCOVER_PACKAGE = "com.xiaomi.discover"

    /** Component class name on Xiaomi hosts (vendor wire name). */
    const val SERVICE_CLASS = "com.miui.referrer.GetAppsReferrerInfoService"
    const val SERVICE_ACTION = "com.miui.referrer.BIND_GET_INSTALL_REFERRER_SERVICE"

    /** Min versionCode for mipicks from Xiaomi / homereferrer docs and AAR. */
    const val MIN_MIPICKS_VERSION_CODE = 4002161L

    /**
     * Seed order (fresh → legacy): mipicks from `homereferrer`, then discover
     * from HyperOS dual-host evidence. Append confirmed packages only.
     */
    val CANDIDATE_PACKAGES: Collection<String> = setOf(
        MIPICKS_PACKAGE,
        DISCOVER_PACKAGE,
    )

    fun isSupportedInstaller(installerPackageName: String?): Boolean {
        return installerPackageName != null && installerPackageName in CANDIDATE_PACKAGES
    }

    /**
     * Prefer the actual installer host first, then remaining candidates in seed order.
     * Keeps dual-host fallback (e.g. disabled mipicks → discover) without picking a
     * sibling host before the installer when both are present.
     */
    fun orderedCandidates(installerPackageName: String?): List<String> {
        if (installerPackageName == null || installerPackageName !in CANDIDATE_PACKAGES) {
            return CANDIDATE_PACKAGES.toList()
        }
        return listOf(installerPackageName) + (CANDIDATE_PACKAGES - installerPackageName)
    }

    /**
     * Per-package version gate. `null` means no min version — rely on install + bind.
     * Discover must not reuse the mipicks min version blindly.
     */
    fun minVersionCode(packageName: String): Long? {
        return when (packageName) {
            MIPICKS_PACKAGE -> MIN_MIPICKS_VERSION_CODE
            else -> null
        }
    }
}
