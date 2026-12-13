package dev.typetype.server.services.offline

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class OfflineMediaTokenService(
    secret: String,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val key = MessageDigest.getInstance("SHA-256")
        .digest("typetype.offline-media.$secret".toByteArray(Charsets.UTF_8))

    fun createToken(videoKey: String): String {
        val expiresAt = nowMillis() + TTL_MS
        return "$expiresAt.${signature(videoKey, expiresAt)}"
    }

    fun verify(videoKey: String, token: String): Boolean {
        if (token.length > MAX_TOKEN_LENGTH) return false
        val expiresAt = token.substringBefore('.').toLongOrNull() ?: return false
        if (expiresAt <= nowMillis()) return false
        val expected = signature(videoKey, expiresAt).toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(token.substringAfter('.').toByteArray(Charsets.UTF_8), expected)
    }

    private fun signature(videoKey: String, expiresAt: Long): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key, HMAC_ALGORITHM))
        return encoder.encodeToString(mac.doFinal("$videoKey.$expiresAt".toByteArray(Charsets.UTF_8)))
    }

    private companion object {
        const val HMAC_ALGORITHM = "HmacSHA256"
        const val TTL_MS = 12L * 60L * 60L * 1000L
        const val MAX_TOKEN_LENGTH = 128
        val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    }
}
