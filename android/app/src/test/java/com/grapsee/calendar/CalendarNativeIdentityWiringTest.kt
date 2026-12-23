package com.grapsee.calendar

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import org.junit.Assert.*
import org.junit.Test

class CalendarNativeIdentityWiringTest {
    private val client = "fictional_public_calendar_client"
    private val issuer = CALENDAR_ANDROID_OAUTH_ISSUER
    private val callback = CALENDAR_ANDROID_CALLBACK
    private val pending = CalendarPendingIdentity("fictional-request-id", "fictional_state_fixture_a9Zd",
        "fictional_nonce_fixture_7ge3", "fictional_challenge", issuer, callback, client, 100, 700)
    private val qIssuer = URLEncoder.encode(issuer, UTF_8.name())
    private val ok = "$callback?code=gsc_fictional.authorized-value&iss=$qIssuer&state=${pending.state}"

    @Test fun guestModeAndIncompleteOrMalformedBuildConfigCannotActivate() {
        assertNull(configuredCalendarIdentity(false, client))
        for (bad in listOf("", "  abcdefghi", "first\"second", "https://random.test")) {
            assertNull(configuredCalendarIdentity(true, bad))
        }
        val configured = checkNotNull(configuredCalendarIdentity(true, client))
        assertEquals(issuer, configured.issuer)
        assertEquals(callback, configured.redirectUri)
        assertEquals("$issuer/api/auth/oauth/revoke", configured.revocationEndpoint)
        assertEquals(setOf("openid","profile","email"), configured.scopes)
    }

    @Test fun exactVerifiedRawResponseRequiresAnExistingOneTimeAttempt() {
        val gate = CalendarRawCallbackGate()
        assertFalse(gate.forward(ok, 120))
        assertTrue(gate.reserve(pending))
        assertFalse(gate.reserve(pending.copy(requestId = "other fictional request")))
        assertFalse(gate.didForward(pending.requestId))
        assertTrue(gate.forward(ok, 120))
        assertTrue(gate.didForward(pending.requestId))
        assertTrue(gate.matchesForwardedCode(pending.requestId,"gsc_fictional.authorized-value"))
        assertFalse(gate.matchesForwardedCode(pending.requestId,"different-fictional-code"))
        assertFalse(gate.matchesForwardedCode("unrelated","gsc_fictional.authorized-value"))
        assertFalse(gate.didForward("other fictional request"))
        assertFalse(gate.forward(ok, 120))
        gate.clear("unrelated request")
        assertTrue(gate.didForward(pending.requestId))
        gate.clear(pending.requestId)
        assertFalse(gate.didForward(pending.requestId))
    }

    @Test fun wrongSchemeEndpointPortPathFragmentAndIssuerCannotReachAppAuth() {
        val gate = CalendarRawCallbackGate()
        assertTrue(gate.reserve(pending))
        listOf(ok.replace("https://grapsee.com", "http://grapsee.com"),
            ok.replace("https://grapsee.com", "https://grapsee.com:443"),
            ok.replace("https://grapsee.com", "https://grapsee.com.invalid"),
            ok.replace("android/callback", "ios/callback"), ok.replace("android/callback", "android/callback/"),
            ok.replace("android/callback", "android/%63allback"), "$ok#private",
            ok.replace(qIssuer, "https%3A%2F%2Fwrong.example"), ok.replace("&iss=$qIssuer", ""))
            .forEach { assertFalse(gate.forward(it, 120)) }
        assertTrue(gate.forward(ok, 120))
    }

    @Test fun invalidParametersExpiredResultsAndStateCannotUseTheGate() {
        val gate = CalendarRawCallbackGate()
        assertTrue(gate.reserve(pending))
        listOf(ok.replace(pending.state, "invalid-state"), "$ok&state=${pending.state}",
            "$ok&code=other_code", "$ok&account=fictional", "$ok&error=access_denied",
            ok.replace("&state=", "&st%61te=")).forEach { assertFalse(gate.forward(it,120)) }
        assertFalse(gate.forward(ok, 99))
        assertFalse(gate.forward(ok, 700))
        assertTrue(gate.forward(ok, 699))
    }

    @Test fun aProviderDenialCanFinishWithoutPretendingItWasACode() {
        val gate = CalendarRawCallbackGate()
        assertTrue(gate.reserve(pending))
        val denial = "$callback?error=access_denied&error_description=The+user+declined.&iss=$qIssuer&state=${pending.state}"
        assertFalse(gate.forward(denial.replace("access_denied", "wrong-"), 120))
        assertTrue(gate.forward(denial, 120))
        assertTrue(gate.didForward(pending.requestId))
        assertFalse(gate.matchesForwardedCode(pending.requestId,"gsc_fictional.authorized-value"))
        assertFalse(gate.forward(ok, 120))
    }
}
