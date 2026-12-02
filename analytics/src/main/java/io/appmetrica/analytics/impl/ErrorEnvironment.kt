package io.appmetrica.analytics.impl

import androidx.annotation.VisibleForTesting
import io.appmetrica.analytics.coreutils.internal.logger.LoggerStorage
import io.appmetrica.analytics.impl.utils.MeasuredJsonMap
import io.appmetrica.analytics.impl.utils.limitation.SimpleMapLimitation
import org.json.JSONObject

internal class ErrorEnvironment private constructor(
    limitationProvider: () -> SimpleMapLimitation
) {

    internal constructor(limitation: SimpleMapLimitation) : this({ limitation })

    internal constructor() : this({
        SimpleMapLimitation(LoggerStorage.getMainPublicOrAnonymousLogger(), TAG)
    })

    private val limitation by lazy(limitationProvider)
    private var values = MeasuredJsonMap()

    @Synchronized
    fun put(key: String, value: String?) {
        if (key.isEmpty()) {
            return
        }
        limitation.tryToAddValue(values, key, value)
    }

    @Synchronized
    fun clear() {
        values = MeasuredJsonMap()
    }

    @Synchronized
    internal fun applyConfig(configValues: Map<String, String?>) {
        configValues.forEach { (key, value) ->
            if (!key.isNullOrEmpty()) {
                limitation.tryToAddValue(values, key, value)
            }
        }
    }

    fun toJsonString(): String? = serialize(snapshot())

    @VisibleForTesting
    fun getEnvironmentValues(): MeasuredJsonMap = snapshot()

    @Synchronized
    private fun snapshot(): MeasuredJsonMap = values.copy()

    private fun MeasuredJsonMap.copy(): MeasuredJsonMap = MeasuredJsonMap().also { copy ->
        forEach { (key, value) -> copy.put(key, value) }
    }

    private fun serialize(map: MeasuredJsonMap): String? =
        if (map.isEmpty()) null else JSONObject(map).toString()

    companion object {
        const val TAG = "Crash Environment"
    }
}
