package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test

class GrapseeIdentitySessionCodecTest {
    private val now = 1_800_000_000_000L
    private val sample = GrapseeIdentitySession("https://issuer.example.org/oidc","sample-client","test-subject","Sample User","user@example.org",
        "local-test-access", now+3_600_000,"sample-id-token")

    @Test fun roundTripAndOptionalProfileNeverLeakThroughToString() {
        val payload = requireNotNull(GrapseeIdentitySessionCodec.encode(sample,now))
        assertEquals(sample,GrapseeIdentitySessionCodec.decode(payload,now+10))
        val absent=sample.copy(displayName=null,email=null,idTokenHint=null)
        assertEquals(absent,GrapseeIdentitySessionCodec.decode(
            requireNotNull(GrapseeIdentitySessionCodec.encode(absent,now)),now))
        assertFalse(sample.toString().contains(sample.accessToken))
        assertFalse(sample.toString().contains(sample.sub))
        assertFalse(sample.toString().contains(requireNotNull(sample.email)))
    }
    @Test fun rejectsExpiredExcessivelyLongAndClockRollback() {
        assertNull(GrapseeIdentitySessionCodec.encode(sample.copy(expiresAtEpochMillis=now),now))
        assertNull(GrapseeIdentitySessionCodec.encode(sample.copy(expiresAtEpochMillis=Long.MAX_VALUE),now))
        val payload=requireNotNull(GrapseeIdentitySessionCodec.encode(sample,now))
        assertNull(GrapseeIdentitySessionCodec.decode(payload,now-1))
        assertNull(GrapseeIdentitySessionCodec.decode(payload,sample.expiresAtEpochMillis))
    }
    @Test fun strictSchemaRejectsTruncatedUnknownTrailingAndMalformedUtf8() {
        val encoded=requireNotNull(GrapseeIdentitySessionCodec.encode(sample,now))
        for(i in 0 until encoded.size)assertNull("truncated at $i",GrapseeIdentitySessionCodec.decode(encoded.copyOf(i),now))
        assertNull(GrapseeIdentitySessionCodec.decode(encoded+byteArrayOf(0),now))
        val unknown=encoded.copyOf();unknown[3]=99
        val formerlyUnbound=encoded.copyOf();formerlyUnbound[3]=1
        assertNull(GrapseeIdentitySessionCodec.decode(formerlyUnbound,now))
        assertNull(GrapseeIdentitySessionCodec.decode(unknown,now))
        // First issuer byte after version, saved time, expiry and issuer length.
        val malformed=encoded.copyOf();malformed[24]=0xC0.toByte()
        assertNull(GrapseeIdentitySessionCodec.decode(malformed,now))
        val unbounded=encoded.copyOf();for(i in 20..23) unbounded[i]=0x7f
        assertNull(GrapseeIdentitySessionCodec.decode(unbounded,now))
    }
    @Test fun rejectsInvalidCredentialsLongProfileAndMalformedUnicode() {
        listOf(
            sample.copy(sub=""),sample.copy(sub="bad\nsubject"),sample.copy(sub="a".repeat(256)),
            sample.copy(accessToken="bad token"),sample.copy(accessToken="a".repeat(8193)),
            sample.copy(idTokenHint="bad\rheader"),
            sample.copy(displayName="a".repeat(513)),
            sample.copy(displayName="é".repeat(257)),
            sample.copy(displayName="\uD800"),sample.copy(email="hello\nworld")
        ).forEach { assertNull(GrapseeIdentitySessionCodec.encode(it,now)) }
        assertNull(GrapseeIdentitySessionCodec.decode(ByteArray(GrapseeIdentitySessionCodec.MAX_PAYLOAD_BYTES+1),now))
    }
    @Test fun exactDeploymentBindingRoundTripsAndInvalidAuthorityIsRejected() {
        val pair=sample.copy(issuer="https://issuer.example.org/oidc/",clientId="Case-Sensitive-Client")
        assertEquals(pair,GrapseeIdentitySessionCodec.decode(
            requireNotNull(GrapseeIdentitySessionCodec.encode(pair,now)),now))
        assertNotEquals(sample,pair)
        listOf(
            "", "http://issuer.example.org", "https://issuer.example.org?query=x",
            "https://issuer.example.org#fragment", "https://user@issuer.example.org",
            "https://ISSUER.example.org/oidc", "https://issuer.example.org/a/../oidc",
            "https://issuer.example.org:0", "https://issuer.example.org:65536",
            "https://issuer.example.org:", "https://issuer.example.org:0443", "https://issuer.example.org./oidc",
            "https://issuer.example.org/"+"a".repeat(1024)
        ).forEach { issuer -> assertNull(issuer,GrapseeIdentitySessionCodec.encode(sample.copy(issuer=issuer),now)) }
        listOf("","contains space","bad\nclient","a".repeat(513)).forEach { client ->
            assertNull(GrapseeIdentitySessionCodec.encode(sample.copy(clientId=client),now))
        }
    }
    @Test fun boundedUnicodeProfileAndTokenAreAccepted() {
        val value=sample.copy(displayName="নমুনা ব্যক্তি",accessToken="a".repeat(8192),idTokenHint="b".repeat(8192))
        val encoded=requireNotNull(GrapseeIdentitySessionCodec.encode(value,now))
        assertEquals(value,GrapseeIdentitySessionCodec.decode(encoded,now))
        assertTrue(encoded.size<=GrapseeIdentitySessionCodec.MAX_PAYLOAD_BYTES)
    }
}
