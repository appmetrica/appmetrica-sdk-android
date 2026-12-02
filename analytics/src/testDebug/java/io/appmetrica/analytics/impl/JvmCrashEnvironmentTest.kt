package io.appmetrica.analytics.impl

import io.appmetrica.analytics.impl.utils.limitation.SimpleMapLimitation
import io.appmetrica.gradle.testutils.CommonTest
import org.assertj.core.api.Assertions.assertThat
import org.json.JSONObject
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions

internal class JvmCrashEnvironmentTest : CommonTest() {

    private val environment = ErrorEnvironment(SimpleMapLimitation(mock(), ErrorEnvironment.TAG))

    @Test
    fun `clear resets the crash environment and its size limit`() {
        environment.applyConfig(mapOf("screen" to "x".repeat(4000)))

        environment.clear()

        assertThat(environment.toJsonString()).isNull()
        environment.put("screen", "y".repeat(4000))
        val crash = JSONObject(environment.toJsonString()!!)
        assertThat(crash.getString("screen")).hasSize(4000)
    }

    @Test
    fun `activation config is applied immediately`() {
        val limitation: SimpleMapLimitation = mock()
        val environment = ErrorEnvironment(limitation)

        environment.applyConfig(mapOf("screen" to "startup"))

        verify(limitation).tryToAddValue(any(), eq("screen"), eq("startup"))
    }

    @Test
    fun `serializing the environment does not replay updates`() {
        val limitation: SimpleMapLimitation = mock()
        val environment = ErrorEnvironment(limitation)
        environment.applyConfig(mapOf("screen" to "startup"))
        environment.put("screen", "current")
        clearInvocations(limitation)

        environment.toJsonString()

        verifyNoInteractions(limitation)
    }

    @Test
    fun `crash environment respects key trimming value length and entry limits`() {
        val key = "k".repeat(50)
        val entries = linkedMapOf(key to "old", "${key}suffix" to "y".repeat(4010))
        (1..31).forEach { entries["key$it"] = "x" }

        environment.applyConfig(entries)

        val crash = JSONObject(environment.toJsonString()!!)
        assertThat(crash.getString(key)).hasSize(4000).startsWith("y")
        assertThat(crash.length()).isEqualTo(30)
        assertThat(crash.has("key30")).isFalse()
    }
}
