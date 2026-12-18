package io.appmetrica.analytics.impl.referrer.service.provider.xiaomi

import io.appmetrica.gradle.testutils.CommonTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

internal class XiaomiReferrerPackagesTest : CommonTest() {

    @Test
    fun `candidate packages are ordered fresh then legacy`() {
        assertThat(XiaomiReferrerPackages.CANDIDATE_PACKAGES).containsExactly(
            XiaomiReferrerPackages.MIPICKS_PACKAGE,
            XiaomiReferrerPackages.DISCOVER_PACKAGE,
        )
    }

    @Test
    fun `isSupportedInstaller accepts all candidate packages`() {
        XiaomiReferrerPackages.CANDIDATE_PACKAGES.forEach { packageName ->
            assertThat(XiaomiReferrerPackages.isSupportedInstaller(packageName)).isTrue()
        }
        assertThat(XiaomiReferrerPackages.isSupportedInstaller("com.unknown.store")).isFalse()
        assertThat(XiaomiReferrerPackages.isSupportedInstaller(null)).isFalse()
    }

    @Test
    fun `minVersionCode applies only to mipicks`() {
        assertThat(XiaomiReferrerPackages.minVersionCode(XiaomiReferrerPackages.MIPICKS_PACKAGE))
            .isEqualTo(XiaomiReferrerPackages.MIN_MIPICKS_VERSION_CODE)
        assertThat(XiaomiReferrerPackages.minVersionCode(XiaomiReferrerPackages.DISCOVER_PACKAGE))
            .isNull()
    }

    @Test
    fun `orderedCandidates prefers installer then remaining seed order`() {
        assertThat(
            XiaomiReferrerPackages.orderedCandidates(XiaomiReferrerPackages.DISCOVER_PACKAGE)
        ).containsExactly(
            XiaomiReferrerPackages.DISCOVER_PACKAGE,
            XiaomiReferrerPackages.MIPICKS_PACKAGE,
        )
        assertThat(
            XiaomiReferrerPackages.orderedCandidates(XiaomiReferrerPackages.MIPICKS_PACKAGE)
        ).containsExactly(
            XiaomiReferrerPackages.MIPICKS_PACKAGE,
            XiaomiReferrerPackages.DISCOVER_PACKAGE,
        )
        assertThat(XiaomiReferrerPackages.orderedCandidates(null))
            .containsExactlyElementsOf(XiaomiReferrerPackages.CANDIDATE_PACKAGES)
        assertThat(XiaomiReferrerPackages.orderedCandidates("com.unknown.store"))
            .containsExactlyElementsOf(XiaomiReferrerPackages.CANDIDATE_PACKAGES)
    }
}
