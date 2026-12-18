package io.appmetrica.analytics.impl.referrer.service.provider.xiaomi

import android.content.Context
import io.appmetrica.analytics.coreutils.internal.services.SafePackageManager
import io.appmetrica.analytics.impl.referrer.service.ReferrerListener
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

internal class XiaomiReferrerProviderTest : CommonTest() {

    private val context: Context = mock()
    private val packageManager: SafePackageManager = mock()

    @get:Rule
    val xiaomiReferrerServiceRule = constructionRule<XiaomiReferrerService>()
    private val xiaomiReferrerService by xiaomiReferrerServiceRule

    private val installerPackageName = XiaomiReferrerPackages.MIPICKS_PACKAGE
    private val provider by setUp {
        XiaomiReferrerProvider(context, packageManager, installerPackageName)
    }

    @Test
    fun `referrerName is xiaomi`() {
        assertThat(provider.referrerName).isEqualTo("xiaomi")
    }

    @Test
    fun `requestReferrer creates XiaomiReferrerService with context and calls requestReferrer`() {
        val listener: ReferrerListener = mock()
        provider.requestReferrer(listener)

        assertThat(xiaomiReferrerServiceRule.constructionMock.constructed()).hasSize(1)
        // Kotlin default ctor args append synthetic placeholders after explicit params.
        assertThat(xiaomiReferrerServiceRule.argumentInterceptor.flatArguments())
            .startsWith(context, packageManager, installerPackageName)
        verify(xiaomiReferrerService).requestReferrer(listener)
    }
}
