package com.grapsee.calendar

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8

// Approved authority and callback binding, not an assertion that either is deployed/registered.
internal const val CALENDAR_ANDROID_OAUTH_ISSUER = "https://api.grapsee.com"
internal const val CALENDAR_ANDROID_CALLBACK_HOST = "grapsee.com"
internal const val CALENDAR_ANDROID_CALLBACK_PATH = "/native/calendar/android/callback"
internal const val CALENDAR_ANDROID_CALLBACK = "https://${CALENDAR_ANDROID_CALLBACK_HOST}${CALENDAR_ANDROID_CALLBACK_PATH}"

internal fun configuredCalendarIdentity(enabled: Boolean, publicClientId: String): CalendarIdentityDeployment? {
    // Build configuration is disabled by default; an ID alone cannot permit network activity.
    if (!enabled || !Regex("[A-Za-z0-9_-]{8,128}").matches(publicClientId)) return null
    val issuer = CALENDAR_ANDROID_OAUTH_ISSUER
    val api = "$issuer/api/auth/oauth"
    return CalendarIdentityDeployment(issuer, "$issuer/.well-known/openid-configuration",
        "$api/authorize", "$api/token", "$api/userinfo", "$api/revoke", "$issuer/.well-known/jwks.json",
        "RS256", CALENDAR_ANDROID_CALLBACK, publicClientId).validated()
}

private data class CheckedIdentityCallback(val code: String?)

private fun checkedCallback(raw: String, pending: CalendarPendingIdentity, now: Long): CheckedIdentityCallback? =
    runCatching {
        require(raw.length in 1..4096 && raw.none { it.code !in 33..126 })
        require(now in pending.createdAtEpochSeconds until pending.deadlineEpochSeconds)
        val uri = URI(raw)
        require(uri.rawFragment == null && raw.substringBefore('?') == pending.redirectUri)
        val parameters = linkedMapOf<String, String>()
        for (part in requireNotNull(uri.rawQuery).split('&')) {
            val pair = part.split('=', limit = 2)
            require(pair.size == 2 && pair[0] in setOf("code", "state", "iss", "error", "error_description"))
            val value = URLDecoder.decode(pair[1], UTF_8.name())
            require(value.length in 1..2048 && value.none { it.isISOControl() } && parameters.put(pair[0], value) == null)
        }
        // The actual provider sends RFC 9207 iss in both success and denial. No exchange before it matches.
        require(parameters["iss"] == pending.issuer && parameters["state"] == pending.state)
        val code = parameters["code"]
        if (code != null) {
            require(parameters.keys == setOf("code", "state", "iss") &&
                code.matches(Regex("[A-Za-z0-9._~-]{8,1024}")))
        } else {
            require(parameters["error"]?.matches(Regex("[A-Za-z0-9_]{1,80}")) == true)
        }
        CheckedIdentityCallback(code)
    }.getOrNull()

/** Accept an exact one-time raw callback before handing it to AppAuth. Nothing persists or logs the URI. */
internal class CalendarRawCallbackGate {
    private var expected: CalendarPendingIdentity? = null
    private var forwarded = false
    private var forwardedCode: String? = null

    @Synchronized
    fun reserve(pending: CalendarPendingIdentity): Boolean {
        if (expected != null) return false
        expected = pending
        forwarded = false
        forwardedCode = null
        return true
    }

    @Synchronized
    fun forward(raw: String, nowEpochSeconds: Long): Boolean {
        val pending = expected ?: return false
        if (forwarded) return false
        val checked = checkedCallback(raw, pending, nowEpochSeconds) ?: return false
        forwardedCode = checked.code
        forwarded = true
        return true
    }

    @Synchronized
    fun didForward(requestId: String): Boolean = expected?.requestId == requestId && forwarded

    @Synchronized
    fun matchesForwardedCode(requestId: String, code: String?): Boolean =
        expected?.requestId == requestId && forwarded && code != null && code == forwardedCode

    @Synchronized
    fun clear(requestId: String) {
        if (expected?.requestId != requestId) return
        expected = null
        forwarded = false
        forwardedCode = null
    }
}
