package com.healthplus.app.data.remote.shop

import com.healthplus.app.di.NetworkModule
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliverySettingsDtoTest {
    private val json = NetworkModule.json()

    @Test
    fun `values equal to their defaults are still sent, as the server requires the currency`() {
        val dto = DeliverySettingsDto(
            currency = "RMB", regions = emptyList(), normal = DeliveryOptionDto(8.0, 6.0, "NEXT_DAY", "18:00"), outFee = 10.0,
            usePaid = false, paid = DeliveryOptionDto(0.0, 12.0, "SAME_DAY", "21:00"), freeShipping = "CONDITIONAL", freeFrom = 99.0,
        )
        val sent = json.parseToJsonElement(json.encodeToString(dto)).jsonObject
        assertEquals("RMB", sent["currency"]?.jsonPrimitive?.content)
        assertEquals("false", sent["usePaid"]?.jsonPrimitive?.content)
        assertTrue("regions" in sent)
    }
}
