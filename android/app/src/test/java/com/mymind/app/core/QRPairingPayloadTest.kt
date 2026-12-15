package com.mymind.app.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class QRPairingPayloadTest {

    @Test
    fun roundTripEncodeDecodeMatchesExactMacOSJsonContract() {
        val payload = QRPairingPayload(
            v = 1,
            token = "ghp_exampleToken123456",
            gistId = "0123456789abcdef0123456789abcdef"
        )

        val rawJson = payload.encode()
        val obj = Json.parseToJsonElement(rawJson).jsonObject

        assertEquals(setOf("v", "token", "gistId"), obj.keys)
        assertEquals(1, obj["v"]?.jsonPrimitive?.int)
        assertEquals(payload.token, obj["token"]?.jsonPrimitive?.content)
        assertEquals(payload.gistId, obj["gistId"]?.jsonPrimitive?.content)

        val decoded = QRPairingPayload.decode(rawJson)
        assertEquals(payload, decoded)

        val decodedWithWhitespace = QRPairingPayload.decode(
            "  \n {\"gistId\":\" 0123456789abcdef0123456789abcdef \",\"token\":\" ghp_exampleToken123456 \",\"v\":1} \n "
        )
        assertEquals(payload, decodedWithWhitespace)
    }

    @Test
    fun decodeAndEncodeRejectInvalidJsonOrUnsupportedVersion() {
        val invalidPayloads = listOf(
            "",
            "not json at all",
            "[]",
            """{"token":"ghp_abc","gistId":"gist-1"}""",
            """{"v":1,"token":"ghp_only_token"}""",
            """{"v":1,"gistId":"gist-only"}""",
            """{"v":0,"token":"ghp_abc","gistId":"gist-1"}""",
            """{"v":2,"token":"ghp_abc","gistId":"gist-1"}""",
            """{"v":1,"token":"","gistId":"gist-1"}""",
            """{"v":1,"token":"   \n ","gistId":"gist-1"}""",
            """{"v":1,"token":"ghp_abc","gistId":""}""",
            """{"v":1,"token":"ghp_abc","gistId":"   "}"""
        )

        for (raw in invalidPayloads) {
            try {
                QRPairingPayload.decode(raw)
                fail("Expected decode failure for payload: $raw")
            } catch (_: QRPairingPayloadException) {
                // Expected
            }
        }

        val invalidModels = listOf(
            QRPairingPayload(v = 2, token = "ghp_abc", gistId = "gist-1"),
            QRPairingPayload(v = 1, token = "   ", gistId = "gist-1"),
            QRPairingPayload(v = 1, token = "ghp_abc", gistId = "")
        )
        for (model in invalidModels) {
            try {
                model.encode()
                fail("Expected encode failure for payload: $model")
            } catch (_: QRPairingPayloadException) {
                // Expected
            }
        }
    }
}
