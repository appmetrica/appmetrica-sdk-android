package io.appmetrica.analytics.impl

import io.appmetrica.analytics.AppMetricaConfig
import io.appmetrica.analytics.AppMetricaLibraryAdapterConfig
import io.appmetrica.analytics.impl.db.preferences.PreferencesClientDbStorage
import io.appmetrica.gradle.testutils.CommonTest
import io.appmetrica.gradle.testutils.rules.MockedConstructionRule.Companion.constructionRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.util.UUID

internal class AnonymousActivationConfigProviderTest : CommonTest() {

    private val savedApiKey = UUID.randomUUID().toString()
    private val configBuilderFromPreferences = AppMetricaConfig.newConfigBuilder(savedApiKey)

    private val configFromLibraryAdapter = AppMetricaConfig.newConfigBuilder(DefaultValues.ANONYMOUS_API_KEY)
        .build()
    private val configFromLibraryAdapterWithAdvTracking =
        AppMetricaConfig.newConfigBuilder(DefaultValues.ANONYMOUS_API_KEY)
            .withAdvIdentifiersTracking(true)
            .build()

    private val preferences: PreferencesClientDbStorage = mock()
    private val savedConfigRepository: SavedAppMetricaConfigRepository = mock {
        on { getValidSavedConfig() } doReturn configBuilderFromPreferences
    }
    private val adapterConfig: AppMetricaLibraryAdapterConfig = mock()

    @get:Rule
    val defaultAnonymousConfigProviderMockedConstructionRule =
        constructionRule<AppMetricaDefaultAnonymousConfigProvider>()
    private val defaultAnonymousConfigProvider by defaultAnonymousConfigProviderMockedConstructionRule

    private val configProvider: AnonymousActivationConfigProvider by setUp {
        AnonymousActivationConfigProvider(preferences, savedConfigRepository)
    }

    @Test
    fun `config if exists in preferences with advIdentifiersTracking in preferences`() {
        whenever(defaultAnonymousConfigProvider.getConfig(adapterConfig))
            .thenReturn(configFromLibraryAdapterWithAdvTracking)
        configBuilderFromPreferences.withAdvIdentifiersTracking(false)

        val config = configProvider.getConfig(adapterConfig)

        assertThat(config.apiKey).isEqualTo(savedApiKey)
        assertThat(config.advIdentifiersTracking).isFalse()
    }

    @Test
    fun `config if exists in preferences without advIdentifiersTracking in preferences`() {
        whenever(defaultAnonymousConfigProvider.getConfig(adapterConfig))
            .thenReturn(configFromLibraryAdapterWithAdvTracking)

        val config = configProvider.getConfig(adapterConfig)

        assertThat(config.apiKey).isEqualTo(savedApiKey)
        assertThat(config.advIdentifiersTracking).isTrue()
    }

    @Test
    fun `config if exists in preferences without advIdentifiersTracking in preferences and adapter`() {
        whenever(defaultAnonymousConfigProvider.getConfig(adapterConfig))
            .thenReturn(configFromLibraryAdapter)

        val config = configProvider.getConfig(adapterConfig)

        assertThat(config.apiKey).isEqualTo(savedApiKey)
        assertThat(config.advIdentifiersTracking).isNull()
    }

    @Test
    fun `config if doesn't exist or expired in preferences`() {
        whenever(defaultAnonymousConfigProvider.getConfig(adapterConfig))
            .thenReturn(configFromLibraryAdapterWithAdvTracking)
        whenever(savedConfigRepository.getValidSavedConfig()).thenReturn(null)

        val config = configProvider.getConfig(adapterConfig)

        assertThat(config.apiKey).isEqualTo(DefaultValues.ANONYMOUS_API_KEY)
        assertThat(config.advIdentifiersTracking).isTrue()
    }
}
