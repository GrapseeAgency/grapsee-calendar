package com.grapsee.calendar

import java.net.URI

/** Deployment parameters must be supplied by verified production registration.
 * This file contains no real issuer, client ID, callback, credential or secret.
 */
internal val IDENTITY_SCOPES: Set<String> = setOf("openid", "profile", "email")

internal data class CalendarIdentityDeployment(
    val issuer: String,
    val discoveryUrl: String,
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val userInfoEndpoint: String,
    val revocationEndpoint: String,
    val jwksUri: String,
    val idTokenSigningAlgorithm: String,
    val redirectUri: String,
    val clientId: String,
    val scopes: Set<String> = IDENTITY_SCOPES,
) {
    fun validated(): CalendarIdentityDeployment {
        val expectedIssuer = strictHttps(issuer)
        val authority = origin(expectedIssuer)
        // Require an explicit, canonical discovery URL belonging to this exact issuer.
        require(discoveryUrl == issuer.trimEnd('/') + "/.well-known/openid-configuration") { "Discovery URL does not match the registered issuer." }
        require(origin(strictHttps(discoveryUrl)) == authority) { "Discovery origin does not match the registered issuer." }
        val endpoints = listOf(authorizationEndpoint, tokenEndpoint, userInfoEndpoint, revocationEndpoint,jwksUri)
        require(endpoints.distinct().size == endpoints.size) { "Registered endpoint URLs must be distinct." }
        endpoints.forEach { require(origin(strictHttps(it)) == authority) { "Endpoint origin does not match the registered issuer." } }
        val callback = strictHttps(redirectUri)
        require(callback.rawPath.isNotBlank() && callback.rawPath != "/") { "A registered HTTPS callback path is required." }
        require(redirectUri !in endpoints && redirectUri != discoveryUrl && redirectUri != issuer) { "Callback cannot be an issuer endpoint." }
        require(clientId.length in 1..256 && clientId.all { it.code in 33..126 }) { "A registered public client identifier is required." }
        require(idTokenSigningAlgorithm=="RS256") { "No supported configured ID-token signing algorithm." }
        require(scopes == IDENTITY_SCOPES) { "Only openid, profile and email identity scopes are allowed." }
        return this
    }

    fun requireDiscovery(metadata: CalendarIdentityDiscovery) {
        validated()
        require(metadata.issuer == issuer) { "Discovery issuer does not match registration." }
        require(metadata.authorizationEndpoint == authorizationEndpoint &&
            metadata.tokenEndpoint == tokenEndpoint && metadata.userInfoEndpoint == userInfoEndpoint &&
            metadata.revocationEndpoint == revocationEndpoint && metadata.jwksUri==jwksUri) { "Discovered endpoints do not match registration." }
        require("S256" in metadata.codeChallengeMethods) { "Issuer must advertise PKCE S256." }
        require("authorization_code" in metadata.grantTypes && "code" in metadata.responseTypes) { "Issuer must advertise Authorization Code flow." }
        require("none" in metadata.tokenEndpointAuthMethods) { "Issuer must support public clients without a client secret." }
        require(idTokenSigningAlgorithm in metadata.idTokenSigningAlgorithms) { "Configured ID-token signature algorithm is not advertised." }
        require(metadata.scopes.containsAll(IDENTITY_SCOPES)) { "Issuer must advertise requested identity scopes." }
    }

    /** Only the explicitly registered endpoints may be passed to a purpose-built transport.
     * Disable automatic HTTP redirects for discovery/token/userinfo/revocation; do not re-post
     * codes or credentials to any changed location. Authorization browser UI follows AppAuth.
     */
    fun permitsDirectEndpointResponse(requestedUrl: String, responseUrl: String, redirected: Boolean): Boolean =
        runCatching {
            validated()
            !redirected && requestedUrl in setOf(discoveryUrl, authorizationEndpoint, tokenEndpoint, userInfoEndpoint, revocationEndpoint,jwksUri) &&
                requestedUrl == responseUrl && strictHttps(responseUrl).isAbsolute
        }.getOrDefault(false)
}

internal data class CalendarIdentityDiscovery(
    val issuer: String,
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val userInfoEndpoint: String,
    val revocationEndpoint: String,
    val jwksUri: String,
    val idTokenSigningAlgorithms: Set<String>,
    val codeChallengeMethods: Set<String>,
    val grantTypes: Set<String>,
    val responseTypes: Set<String>,
    val tokenEndpointAuthMethods: Set<String>,
    val scopes: Set<String>,
)

private fun strictHttps(value: String): URI {
    require(value.length in 9..2048 && value.all { it.code in 33..126 }) { "An explicit HTTPS URL is required." }
    val uri = runCatching { URI(value) }.getOrElse { error("Malformed identity URL.") }
    require(uri.scheme == "https" && !uri.isOpaque && uri.host != null && uri.rawUserInfo == null &&
        uri.rawQuery == null && uri.rawFragment == null && uri.port in listOf(-1, 443)) { "Identity URLs must use secure HTTPS without credentials, query or fragment." }
    // Prevent ambiguous authorities, non-canonical path rewriting, encoded separators
    // or misleading hostnames. Registration can deliberately specify a different callback host.
    val host = uri.host
    require(host == host.lowercase(java.util.Locale.ROOT) && host.matches(Regex("[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?")) &&
        host.contains('.') && host.length<=253 && host.split('.').all{it.matches(Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))} &&
        !host.matches(Regex("[0-9.]+")) && !host.endsWith(".localhost") && !host.endsWith(".local") &&
        (uri.rawAuthority == if(uri.port == 443) "$host:443" else host)) { "Identity URL authority is not canonical." }
    val rawPath=uri.rawPath.orEmpty()
    require(rawPath.isEmpty() || (rawPath.startsWith('/') && !rawPath.contains("//") &&
        !rawPath.contains('%') && uri.normalize().rawPath == rawPath)) { "Identity URL path is not canonical." }
    return uri
}
private fun origin(uri: URI): String = "https://${uri.host}:443"

/**
 * All values must come from the established protocol/signature verifier and the
 * actual AppAuth callback, never from an unverified decoded JWT or claimed JSON.
 * This type is a trust-boundary contract, not a cryptographic verification API.
 */
internal data class CalendarVerifiedIdentityResult(
    val requestId: String,
    val callbackState: String,
    val nonce: String,
    val codeChallenge: String,
    val signatureAlgorithm: String,
    val issuer: String,
    val redirectUri: String,
    val clientId: String,
    val subject: String,
    val userInfoSubject: String,
    val audience: Set<String>,
    val authorizedParty: String? = null,
    val issuedAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
)

/** Identity only, never service grants or access/refresh tokens. */
internal data class CalendarIdentityPrincipal(
    val issuer: String,
    val subject: String,
    val clientId: String,
    val expiresAtEpochSeconds: Long,
)

internal data class CalendarPendingIdentity(
    val requestId: String,
    val state: String,
    val nonce: String,
    val codeChallenge: String,
    val issuer: String,
    val redirectUri: String,
    val clientId: String,
    val createdAtEpochSeconds: Long,
    val deadlineEpochSeconds: Long,
)

internal const val IDENTITY_REQUEST_LIFETIME_SECONDS = 600L
private const val ALLOWED_CLOCK_SKEW_SECONDS = 60L
private val randomParameter = Regex("[A-Za-z0-9_-]{32,256}")
private val idParameter = Regex("[A-Za-z0-9_-]{16,256}")
private val base64UrlSha256 = Regex("[A-Za-z0-9_-]{43}")

/**
 * Process-memory, single-use state. The caller obtains independent high-entropy
 * state/nonce and the S256 challenge from a secure RNG/established PKCE library.
 * No verifier, authorization code or credentials are stored by this policy.
 */
internal class CalendarIdentityTransaction {
    private var pending: CalendarPendingIdentity? = null
    private var registered: CalendarIdentityDeployment? = null

    @Synchronized
    fun begin(
        config: CalendarIdentityDeployment,
        metadata: CalendarIdentityDiscovery,
        requestId: String,
        state: String,
        nonce: String,
        codeChallenge: String,
        nowEpochSeconds: Long,
    ): CalendarPendingIdentity {
        // Replace/revoke any earlier pending request before validating the new one.
        pending = null
        registered = null
        config.requireDiscovery(metadata)
        require(idParameter.matches(requestId) && randomParameter.matches(state) && randomParameter.matches(nonce) &&
            base64UrlSha256.matches(codeChallenge) && setOf(requestId,state,nonce,codeChallenge).size == 4) { "Independent request and PKCE parameters are required." }
        require(nowEpochSeconds in 1..(Long.MAX_VALUE - IDENTITY_REQUEST_LIFETIME_SECONDS)) { "Invalid request clock." }
        registered=config.copy(scopes=config.scopes.toSet())
        return CalendarPendingIdentity(requestId,state,nonce,codeChallenge,config.issuer,config.redirectUri,config.clientId,
            nowEpochSeconds,nowEpochSeconds+IDENTITY_REQUEST_LIFETIME_SECONDS).also{pending=it}
    }

    @Synchronized fun current(): CalendarPendingIdentity? = pending
    @Synchronized fun cancel() { pending = null;registered=null }

    /** Fail closed, consuming the pending request on all success/failure paths. */
    @Synchronized
    fun finish(
        config: CalendarIdentityDeployment,
        result: CalendarVerifiedIdentityResult,
        nowEpochSeconds: Long,
    ): CalendarIdentityPrincipal? {
        val request = pending
        val deployment=registered
        pending = null
        registered = null
        if(request==null || deployment==null) return null
        return runCatching {
            config.validated()
            require(config==deployment)
            require(nowEpochSeconds in request.createdAtEpochSeconds until request.deadlineEpochSeconds)
            require(request.issuer == config.issuer && request.redirectUri == config.redirectUri && request.clientId == config.clientId)
            require(result.requestId==request.requestId && result.callbackState==request.state && result.nonce==request.nonce && result.codeChallenge==request.codeChallenge)
            require(result.signatureAlgorithm==deployment.idTokenSigningAlgorithm)
            require(result.issuer==request.issuer && result.redirectUri==request.redirectUri && result.clientId==request.clientId)
            // Conservative single-client identity contract. Multi-audience tokens are not accepted.
            require(result.audience==setOf(request.clientId) && (result.authorizedParty==null || result.authorizedParty==request.clientId))
            require(result.subject.isNotBlank() && result.subject.length<=255 && result.subject.all{it.code in 33..126} &&
                result.subject==result.userInfoSubject)
            val oldest = (request.createdAtEpochSeconds-ALLOWED_CLOCK_SKEW_SECONDS).coerceAtLeast(0)
            val newest = if(nowEpochSeconds > Long.MAX_VALUE-ALLOWED_CLOCK_SKEW_SECONDS) Long.MAX_VALUE else nowEpochSeconds+ALLOWED_CLOCK_SKEW_SECONDS
            require(result.issuedAtEpochSeconds in oldest..newest)
            require(result.expiresAtEpochSeconds > nowEpochSeconds && result.expiresAtEpochSeconds > result.issuedAtEpochSeconds)
            CalendarIdentityPrincipal(result.issuer,result.subject,result.clientId,result.expiresAtEpochSeconds)
        }.getOrNull()
    }
}
