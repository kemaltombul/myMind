package com.mymind.app.core

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

sealed class QRPairingPayloadException(message: String) : Exception(message) {
    data class UnsupportedVersion(val version: Int) :
        QRPairingPayloadException("Unsupported QR pairing version: $version")
    data object EmptyToken :
        QRPairingPayloadException("QR pairing payload token cannot be empty.")
    data object EmptyGistId :
        QRPairingPayloadException("QR pairing payload gistId cannot be empty.")
    data object InvalidJson :
        QRPairingPayloadException("QR pairing payload is not valid JSON.")
}

@Serializable
data class QRPairingPayload(
    @Required val v: Int = CURRENT_VERSION,
    val token: String,
    val gistId: String
) {
    fun encode(): String {
        val normalized = validated()
        return MyMindJson.compactJson.encodeToString(normalized)
    }

    private fun validated(): QRPairingPayload {
        if (v != CURRENT_VERSION) {
            throw QRPairingPayloadException.UnsupportedVersion(v)
        }
        val trimmedToken = token.trim { it.isWhitespace() }
        if (trimmedToken.isEmpty()) {
            throw QRPairingPayloadException.EmptyToken
        }
        val trimmedGistId = gistId.trim { it.isWhitespace() }
        if (trimmedGistId.isEmpty()) {
            throw QRPairingPayloadException.EmptyGistId
        }
        return QRPairingPayload(v = v, token = trimmedToken, gistId = trimmedGistId)
    }

    companion object {
        const val CURRENT_VERSION = 1

        fun decode(raw: String): QRPairingPayload {
            val trimmed = raw.trim { it.isWhitespace() }
            if (trimmed.isEmpty()) {
                throw QRPairingPayloadException.InvalidJson
            }
            val decoded = try {
                MyMindJson.compactJson.decodeFromString<QRPairingPayload>(trimmed)
            } catch (_: SerializationException) {
                throw QRPairingPayloadException.InvalidJson
            } catch (_: IllegalArgumentException) {
                throw QRPairingPayloadException.InvalidJson
            }
            return decoded.validated()
        }
    }
}
