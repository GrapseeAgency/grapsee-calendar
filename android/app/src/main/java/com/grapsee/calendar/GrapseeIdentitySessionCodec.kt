package com.grapsee.calendar

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.URI
import java.util.Locale
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Already authenticated, short-lived identity session; this model does not authenticate
 * tokens or assert that optional profile attributes were verified. Never print credentials.
 */
internal data class GrapseeIdentitySession(
    val issuer: String,
    val clientId: String,
    val sub: String,
    val displayName: String?,
    val email: String?,
    val accessToken: String,
    val expiresAtEpochMillis: Long,
    val idTokenHint: String? = null,
) {
    override fun toString(): String = "GrapseeIdentitySession([redacted])"
}

/** Strict, bounded binary schema (no duplicate or unknown fields), then authenticated encryption. */
internal object GrapseeIdentitySessionCodec {
    private const val VERSION = 2
    internal const val MAX_PAYLOAD_BYTES = 20 * 1024
    internal const val MAX_SESSION_MILLIS = 24L * 60 * 60 * 1000
    private const val ISSUER_MAX = 1024
    private const val CLIENT_ID_MAX = 512
    private const val SUB_MAX = 255
    private const val PROFILE_MAX = 512
    private const val TOKEN_MAX = 8192

    private fun asciiCredential(value: String): Boolean =
        value.isNotEmpty() && value.all { it.code in 0x21..0x7e }

    // Verify syntax only; registration and exact expected issuer/client binding belong
    // to the authorization bridge. Never normalize the identifier that will be compared.
    private fun canonicalIssuer(value: String): Boolean {
        if (value.length !in 1..ISSUER_MAX || !asciiCredential(value)) return false
        return runCatching {
            val uri = URI(value)
            val host = uri.host ?: return false
            val authority = host + if (uri.port == -1) "" else ":${uri.port}"
            uri.scheme == "https" && host.isNotBlank() && !host.endsWith('.') &&
                host == host.lowercase(Locale.ROOT) && uri.rawAuthority == authority &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                (uri.port == -1 || uri.port in 1..65535) &&
                uri.toASCIIString() == value && uri.normalize().toASCIIString() == value
        }.getOrDefault(false)
    }

    private fun profileText(value: String): Boolean =
        value.isNotBlank() && value.none { Character.isISOControl(it) }

    private fun valid(session: GrapseeIdentitySession, savedAt: Long, now: Long): Boolean =
        now > 0 && savedAt > 0 && savedAt <= now &&
            session.expiresAtEpochMillis > now &&
            session.expiresAtEpochMillis - savedAt in 1..MAX_SESSION_MILLIS &&
            canonicalIssuer(session.issuer) &&
            asciiCredential(session.clientId) && session.clientId.length <= CLIENT_ID_MAX &&
            asciiCredential(session.sub) && session.sub.length <= SUB_MAX &&
            (session.displayName?.let(::profileText) ?: true) &&
            (session.email?.let(::profileText) ?: true) &&
            asciiCredential(session.accessToken) && session.accessToken.length <= TOKEN_MAX &&
            (session.idTokenHint?.let { asciiCredential(it) && it.length <= TOKEN_MAX } ?: true)

    private fun strictUtf8(value: String): ByteArray {
        val buffer = StandardCharsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(CharBuffer.wrap(value))
        return ByteArray(buffer.remaining()).also { bytes ->
            buffer.get(bytes)
            if (buffer.hasArray()) buffer.array().fill(0)
        }
    }

    private fun DataOutputStream.writeValue(value: String?, limit: Int) {
        if (value == null) { writeInt(-1); return }
        require(value.length <= limit)
        val bytes = strictUtf8(value)
        try {
            require(bytes.size in 1..limit)
            writeInt(bytes.size)
            write(bytes)
        } finally { bytes.fill(0) }
    }

    private fun DataInputStream.readValue(limit: Int, nullable: Boolean): String? {
        val size = readInt()
        if (nullable && size == -1) return null
        require(size in 1..limit)
        val bytes = ByteArray(size)
        return try {
            readFully(bytes)
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } finally { bytes.fill(0) }
    }

    /** Null on invalid/expired, excessive, or malformed input. No exception detail escapes. */
    fun encode(session: GrapseeIdentitySession, nowEpochMillis: Long): ByteArray? {
        if (!valid(session, nowEpochMillis, nowEpochMillis)) return null
        val bytes = object : ByteArrayOutputStream(2048) {
            fun erase() { buf.fill(0); reset() }
        }
        return try {
            DataOutputStream(bytes).use { data ->
                data.writeInt(VERSION)
                data.writeLong(nowEpochMillis)
                data.writeLong(session.expiresAtEpochMillis)
                data.writeValue(session.issuer, ISSUER_MAX)
                data.writeValue(session.clientId, CLIENT_ID_MAX)
                data.writeValue(session.sub, SUB_MAX)
                data.writeValue(session.displayName, PROFILE_MAX)
                data.writeValue(session.email, PROFILE_MAX)
                data.writeValue(session.accessToken, TOKEN_MAX)
                data.writeValue(session.idTokenHint, TOKEN_MAX)
            }
            require(bytes.size() in 1..MAX_PAYLOAD_BYTES)
            bytes.toByteArray()
        } catch (_: Exception) { null } finally { bytes.erase() }
    }

    /** Caller owns and zeroes the decrypted byte array. Clock rollback before save rejects the record. */
    fun decode(bytes: ByteArray, nowEpochMillis: Long): GrapseeIdentitySession? {
        if (bytes.size !in 1..MAX_PAYLOAD_BYTES) return null
        return try {
            DataInputStream(ByteArrayInputStream(bytes)).use { data ->
                require(data.readInt() == VERSION)
                val savedAt = data.readLong()
                val expiry = data.readLong()
                val issuer = requireNotNull(data.readValue(ISSUER_MAX, false))
                val clientId = requireNotNull(data.readValue(CLIENT_ID_MAX, false))
                val sub = requireNotNull(data.readValue(SUB_MAX, false))
                val name = data.readValue(PROFILE_MAX, true)
                val email = data.readValue(PROFILE_MAX, true)
                val token = requireNotNull(data.readValue(TOKEN_MAX, false))
                val hint = data.readValue(TOKEN_MAX, true)
                require(data.read() == -1)
                val session = GrapseeIdentitySession(issuer, clientId, sub, name, email, token, expiry, hint)
                session.takeIf { valid(it, savedAt, nowEpochMillis) }
            }
        } catch (_: Exception) { null }
    }
}
