package org.pide.bcsr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** T-M5-019 SN-04: feature_window.json and state_estimate.json are valid JSON that round-trips. */
class StoredJsonTest {
    @Test fun featureAndStateRowsAreJson() {
        val features = mapOf("unlock_count" to 3.0, "night_screen_min" to 12.5, "app_switch_entropy" to 0.0)
        val parsed = Json.parseToJsonElement(jsonOf(features)).jsonObject
        assertEquals(features, parsed.mapValues { it.value.jsonPrimitive.double })
        val probs = mapOf("CS-01" to 0.7, "CS-02" to 0.3)
        assertEquals(probs, Json.parseToJsonElement(jsonOf(probs)).jsonObject.mapValues { it.value.jsonPrimitive.double })
        assertEquals("{}", jsonOf(emptyMap()))
    }
}
