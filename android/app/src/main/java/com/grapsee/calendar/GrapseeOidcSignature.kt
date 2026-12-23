package com.grapsee.calendar

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.KeyOperation
import java.security.MessageDigest
import java.util.Base64
import java.nio.charset.StandardCharsets.US_ASCII
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jwt.SignedJWT

internal data class CalendarSignedIdentityClaims(
    val algorithm:String,val issuer:String,val subject:String,val nonce:String,
    val audience:Set<String>,val authorizedParty:String?,val issuedAt:Long,val expiresAt:Long,
)

/** Established Nimbus signature verification; known deployment JWKS only, never follow token-supplied URLs. */
internal fun verifyCalendarIdToken(token:String,jwks:String,expectedAlgorithm:String,bearer:String):CalendarSignedIdentityClaims {
    require(token.length in 1..24_576 && jwks.length in 1..65_536 &&
        bearer.length in 1..16_384 && bearer.all { it.code in 33..126 })
    require(expectedAlgorithm=="RS256")
    val signed=SignedJWT.parse(token)
    val header=signed.header
    require(header.algorithm==JWSAlgorithm.RS256 && header.criticalParams.orEmpty().isEmpty() &&
        header.toJSONObject().keys.none { it in setOf("jku","jwk","x5u","x5c","x5t","x5t#S256","b64","crit") })
    val kid=header.keyID?.takeIf{it.length in 1..128 && it.all { c -> c.code in 33..126 }} ?: error("Identity key identifier is required.")
    val keys=JWKSet.parse(jwks).keys
    require(keys.size in 1..32)
    // Count matching identifiers across every key type, then require one exact signing key.
    val key=keys.single { it.keyID==kid } as? RSAKey ?: error("Identity signing key is not RSA.")
    require(!key.isPrivate && key.keyUse==KeyUse.SIGNATURE && key.algorithm==JWSAlgorithm.RS256 &&
        (key.keyOperations==null || key.keyOperations==setOf(KeyOperation.VERIFY)) &&
        key.toJSONObject().keys.none { it in setOf("d","p","q","dp","dq","qi","oth","jku","x5u","x5c") })
    val rsa=key.toRSAPublicKey()
    require(rsa.modulus.bitLength() in 2048..4096 && rsa.publicExponent==java.math.BigInteger.valueOf(65537))
    require(signed.verify(RSASSAVerifier(rsa)))
    val claims=signed.jwtClaimsSet
    // The provider signs at_hash with every issued access token. Verify the exact
    // bearer association before userinfo, persistence or any token-authenticated request.
    val expected=Base64.getUrlEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(bearer.toByteArray(US_ASCII)).copyOf(16))
    val actual=requireNotNull(claims.getStringClaim("at_hash"))
    require(actual.matches(Regex("[A-Za-z0-9_-]{22}")) &&
        MessageDigest.isEqual(expected.toByteArray(US_ASCII),actual.toByteArray(US_ASCII)))
    require(claims.audience?.size==1)
    return CalendarSignedIdentityClaims(
        algorithm=header.algorithm.name,issuer=requireNotNull(claims.issuer),subject=requireNotNull(claims.subject),
        nonce=requireNotNull(claims.getStringClaim("nonce")),audience=requireNotNull(claims.audience).toSet(),
        authorizedParty=claims.getStringClaim("azp"),issuedAt=requireNotNull(claims.issueTime).time/1000,
        expiresAt=requireNotNull(claims.expirationTime).time/1000,
    )
}
