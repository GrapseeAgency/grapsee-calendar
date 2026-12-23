package com.grapsee.calendar

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.util.Date
import org.junit.Assert.*
import org.junit.Test

class GrapseeOidcSignatureTest {
    private fun key(id:String):RSAKey {
        val generator=KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}
        val k=generator.generateKeyPair()
        return RSAKey.Builder(k.public as RSAPublicKey).privateKey(k.private as RSAPrivateKey)
            .keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.RS256).keyID(id).build()
    }
    private fun fixture(key:RSAKey):String {
        val signed=SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(),
            JWTClaimsSet.Builder().issuer("https://oidc.fixture.example").subject("fictional-user")
                .audience("fictional-calendar-client").claim("nonce","fictional-fixture-nonce")
                .issueTime(Date(1_750_000_000_000)).expirationTime(Date(1_750_000_060_000)).build())
        signed.sign(RSASSASigner(key.toRSAPrivateKey()))
        return signed.serialize()
    }
    @Test fun signedDirectTokenIsAcceptedByConfiguredPublicKey() {
        val k=key("fixture-rsa-signing-key")
        val c=verifyCalendarIdToken(fixture(k),JWKSet(k.toPublicJWK()).toString(),"RS256")
        assertEquals("fictional-user",c.subject)
        assertEquals(setOf("fictional-calendar-client"),c.audience)
        assertEquals("fictional-fixture-nonce",c.nonce)
        assertEquals(1_750_000_060L,c.expiresAt)
    }
    @Test fun aDifferentFixtureSignerDoesNotVerifyAgainstRegisteredPublicKey() {
        val expected=key("one-registered-key")
        val other=key("one-registered-key")
        assertThrows(IllegalArgumentException::class.java) {
            verifyCalendarIdToken(fixture(other),JWKSet(expected.toPublicJWK()).toString(),"RS256")
        }
    }
    @Test fun scopeDoesNotPermitSelectingAnUnconfiguredSignatureAlgorithm() {
        val k=key("fixture-rsa-signing-key")
        assertThrows(IllegalArgumentException::class.java) {
            verifyCalendarIdToken(fixture(k),JWKSet(k.toPublicJWK()).toString(),"RS384")
        }
    }
}
