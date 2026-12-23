package com.grapsee.calendar

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jwt.SignedJWT

internal data class CalendarSignedIdentityClaims(
    val algorithm:String,val issuer:String,val subject:String,val nonce:String,
    val audience:Set<String>,val authorizedParty:String?,val issuedAt:Long,val expiresAt:Long,
)

/** Established Nimbus signature verification; known deployment JWKS only, never follow token-supplied URLs. */
internal fun verifyCalendarIdToken(token:String,jwks:String,expectedAlgorithm:String):CalendarSignedIdentityClaims {
    require(expectedAlgorithm=="RS256")
    val signed=SignedJWT.parse(token)
    val header=signed.header
    require(header.algorithm==JWSAlgorithm.RS256 && header.criticalParams.orEmpty().isEmpty())
    val kid=header.keyID?.takeIf{it.isNotBlank()&&it.length<=200} ?: error("Identity key identifier is required.")
    val key=JWKSet.parse(jwks).keys.filterIsInstance<RSAKey>().single {
        it.keyID==kid && !it.isPrivate &&
            (it.keyUse==null || it.keyUse==KeyUse.SIGNATURE) &&
            (it.algorithm==null || it.algorithm==JWSAlgorithm.RS256)
    }
    val rsa=key.toRSAPublicKey()
    require(rsa.modulus.bitLength()>=2048)
    require(signed.verify(RSASSAVerifier(rsa)))
    val claims=signed.jwtClaimsSet
    return CalendarSignedIdentityClaims(
        algorithm=header.algorithm.name,issuer=requireNotNull(claims.issuer),subject=requireNotNull(claims.subject),
        nonce=requireNotNull(claims.getStringClaim("nonce")),audience=requireNotNull(claims.audience).toSet(),
        authorizedParty=claims.getStringClaim("azp"),issuedAt=requireNotNull(claims.issueTime).time/1000,
        expiresAt=requireNotNull(claims.expirationTime).time/1000,
    )
}
