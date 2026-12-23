package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarNativeIdentityPolicyTest {
    private val config=CalendarIdentityDeployment(
        issuer="https://identity.example/tenant",discoveryUrl="https://identity.example/tenant/.well-known/openid-configuration",
        authorizationEndpoint="https://identity.example/authorize",tokenEndpoint="https://identity.example/token",
        userInfoEndpoint="https://identity.example/userinfo",revocationEndpoint="https://identity.example/revoke",
        jwksUri="https://identity.example/keys",idTokenSigningAlgorithm="RS256",
        redirectUri="https://calendar.example/oidc/callback",clientId="fictional-public-client")
    private val discovery=CalendarIdentityDiscovery(config.issuer,config.authorizationEndpoint,config.tokenEndpoint,
        config.userInfoEndpoint,config.revocationEndpoint,config.jwksUri,setOf("RS256"),setOf("S256"),
        setOf("authorization_code"),setOf("code"),setOf("none"),IDENTITY_SCOPES)
    // Deterministic synthetic values are used solely for validation tests; production
    // must obtain independent secure random values from the actual authorization library.
    private val request="request1234567890"
    private val state="s".repeat(43)
    private val nonce="n".repeat(43)
    private val challenge="c".repeat(43)
    private val now=1_800_000_000L
    private val verified=CalendarVerifiedIdentityResult(
        requestId=request,callbackState=state,nonce=nonce,codeChallenge=challenge,signatureAlgorithm="RS256",
        issuer=config.issuer,redirectUri=config.redirectUri,clientId=config.clientId,
        subject="synthetic-sub",userInfoSubject="synthetic-sub",audience=setOf(config.clientId),
        issuedAtEpochSeconds=now+10,expiresAtEpochSeconds=now+3600)
    private fun fresh()=CalendarIdentityTransaction().apply{begin(config,discovery,request,state,nonce,challenge,now)}
    private fun rejected(config:CalendarIdentityDeployment)=assertTrue(runCatching{config.validated()}.isFailure)

    @Test fun explicitFictionalDeploymentAndDiscoveryPermitSingleVerifiedIdentity(){
        assertEquals(config,config.validated())
        config.requireDiscovery(discovery)
        val tx=fresh()
        assertEquals(CalendarIdentityPrincipal(config.issuer,"synthetic-sub",config.clientId,now+3600),tx.finish(config,verified,now+11))
        assertNull(tx.current())
        assertNull(tx.finish(config,verified,now+12))
    }
    @Test fun insecureOrAmbiguousDeploymentRejected(){
        listOf("http://identity.example/token","https://evil.example/token","https://identity.example:8443/token",
            "https://identity.example@evil.example/token","https://identity.example/token?x=1","https://identity.example/token#fragment",
            "https://identity.example/a/../token","https://identity.example/%2Ftoken","https://identity.example//token",
            "https://identity.example./token","https://IDENTITY.example/token").forEach{rejected(config.copy(tokenEndpoint=it))}
        listOf("https://127.0.0.1/callback","https://localhost/callback","https://client.localhost/callback","https://host.local/callback",
            "https://calendar.example:9000/callback","http://calendar.example/callback","https://calendar.example/",
            "https://calendar.example/callback#fragment","https://calendar.example/callback?x=1").forEach{rejected(config.copy(redirectUri=it))}
        rejected(config.copy(discoveryUrl="https://identity.example/other/.well-known/openid-configuration"))
        rejected(config.copy(jwksUri="https://different.example/keys"))
        rejected(config.copy(idTokenSigningAlgorithm="none"))
        rejected(config.copy(idTokenSigningAlgorithm="HS256"))
        rejected(config.copy(clientId=""))
        rejected(config.copy(scopes=IDENTITY_SCOPES+"calendar.write"))
        rejected(config.copy(scopes=setOf("openid")))
    }
    @Test fun metadataMustAdvertisePinnedEndpointsAndPublicCodePkceSignatureCapabilities(){
        listOf(discovery.copy(issuer=config.issuer+"/"),discovery.copy(tokenEndpoint=config.tokenEndpoint+"/"),
            discovery.copy(jwksUri="https://identity.example/otherkeys"),discovery.copy(codeChallengeMethods=setOf("plain")),
            discovery.copy(grantTypes=setOf("implicit")),discovery.copy(responseTypes=setOf("id_token")),
            discovery.copy(tokenEndpointAuthMethods=setOf("client_secret_basic")),discovery.copy(scopes=setOf("openid")),
            discovery.copy(idTokenSigningAlgorithms=setOf("none")),discovery.copy(idTokenSigningAlgorithms=emptySet())).forEach{wrong->
            assertTrue(runCatching{config.requireDiscovery(wrong)}.isFailure)
            assertTrue(runCatching{CalendarIdentityTransaction().begin(config,wrong,request,state,nonce,challenge,now)}.isFailure)
        }
    }
    @Test fun directEndpointTransportCannotFollowChangedResponseUrls(){
        assertTrue(config.permitsDirectEndpointResponse(config.jwksUri,config.jwksUri,false))
        assertTrue(config.permitsDirectEndpointResponse(config.tokenEndpoint,config.tokenEndpoint,false))
        assertFalse(config.permitsDirectEndpointResponse(config.tokenEndpoint,config.tokenEndpoint,true))
        assertFalse(config.permitsDirectEndpointResponse(config.tokenEndpoint,"https://identity.example/other",false))
        assertFalse(config.permitsDirectEndpointResponse(config.tokenEndpoint,"https://other.example/token",true))
        assertFalse(config.permitsDirectEndpointResponse(config.redirectUri,config.redirectUri,false))
    }
    @Test fun stateNonceRequestPkceAndSignatureAreBoundAndConsumedOnFailure(){
        listOf(verified.copy(requestId="other"),verified.copy(callbackState=nonce),verified.copy(nonce=state),
            verified.copy(codeChallenge="d".repeat(43)),verified.copy(signatureAlgorithm="none"),
            verified.copy(issuer=config.issuer+"/"),verified.copy(redirectUri=config.redirectUri+"/"),
            verified.copy(clientId="other"),verified.copy(audience=setOf("other")),
            verified.copy(audience=setOf(config.clientId,"other")),verified.copy(authorizedParty="other"),
            verified.copy(subject="another"),verified.copy(userInfoSubject="another"),verified.copy(subject="",userInfoSubject="")).forEach{invalid->
            val tx=fresh();assertNull(tx.finish(config,invalid,now+11));assertNull(tx.finish(config,verified,now+11))
        }
    }
    @Test fun configSnapshotAndExpiryClockBoundsEnforced(){
        assertNull(fresh().finish(config.copy(tokenEndpoint="https://identity.example/other-token"),verified,now+11))
        assertNull(fresh().finish(config,verified,now+IDENTITY_REQUEST_LIFETIME_SECONDS))
        assertNull(fresh().finish(config,verified,now-1))
        assertNull(fresh().finish(config,verified.copy(expiresAtEpochSeconds=now+11),now+11))
        assertNull(fresh().finish(config,verified.copy(issuedAtEpochSeconds=now-61),now+11))
        assertNull(fresh().finish(config,verified.copy(issuedAtEpochSeconds=now+72),now+11))
    }
    @Test fun cancellationReplacementAndProcessLossRejectOldCallback(){
        val tx=fresh();tx.cancel();assertNull(tx.finish(config,verified,now+11))
        assertNull(CalendarIdentityTransaction().finish(config,verified,now+11))
        val replaced=fresh()
        replaced.begin(config,discovery,"differentRequest123","a".repeat(43),"b".repeat(43),"d".repeat(43),now+3)
        assertNull(replaced.finish(config,verified,now+11))
        val invalid=fresh()
        assertTrue(runCatching{invalid.begin(config,discovery,request,state,state,challenge,now)}.isFailure)
        assertNull(invalid.finish(config,verified,now+11))
    }
}
