package com.grapsee.calendar

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Private opt-in identity only. No calendar/mail data, refresh token, password, network, or
 * platform permission. The AndroidKeyStore key is non-exportable; no software fallback.
 *
 * All operations fail closed and expose no exception detail. Call on an IO dispatcher.
 * There is one fixed record and one fixed alias per app install (single app process).
 */
internal class GrapseeIdentitySessionStore(context: Context) {
    private val base = File(context.applicationContext.noBackupFilesDir, FILENAME)
    private val storage = AtomicFile(base)
    // Durable, non-sensitive tombstone. Never restore a session after explicit removal starts.
    private val removalMarker = File(context.applicationContext.noBackupFilesDir, "grapsee-identity-removal-pending")

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        // Storage identity remains stable; envelope and AAD v2 deliberately reject
        // unbound v1 records so load invalidates their file and alias.
        const val ALIAS = "com.grapsee.calendar.identity.session.aes.v1"
        const val FILENAME = "grapsee-identity-session-v1.sealed"
        const val VERSION = 2
        const val MAGIC = 0x47534944 // GSID
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val TAG_BYTES = TAG_BITS / 8
        const val MAX_SEALED_BYTES = GrapseeIdentitySessionCodec.MAX_PAYLOAD_BYTES + TAG_BYTES + 64
        val AAD = "GrapseeCalendar:opt-in-identity-session:v2".toByteArray(Charsets.UTF_8)
        val LOCK = Any()
        // If deletion fails, this process never restores the old record. A later successful
        // authenticated save may replace it. The caller must not report failed clear as unlink.
        var suspended = false
        var removalPending = false
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(ALIAS, null) as? SecretKey

    private fun saveKey(): SecretKey {
        val store = keyStore()
        if (store.containsAlias(ALIAS)) return requireNotNull(store.getKey(ALIAS, null) as? SecretKey)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    private fun readBounded(input: InputStream): ByteArray {
        val bytes = ByteArray(MAX_SEALED_BYTES + 1)
        try {
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n < 0) break
                require(n > 0)
                count += n
            }
            require(count in 1..MAX_SEALED_BYTES)
            return bytes.copyOf(count)
        } finally { bytes.fill(0) }
    }

    private fun encrypt(payload: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        // The provider creates a fresh random IV. Never supply an IV on encryption.
        cipher.init(Cipher.ENCRYPT_MODE, saveKey())
        cipher.updateAAD(AAD)
        val iv = cipher.iv
        require(iv.size == IV_BYTES)
        val ciphertext = cipher.doFinal(payload)
        try {
            require(ciphertext.size in TAG_BYTES+1..GrapseeIdentitySessionCodec.MAX_PAYLOAD_BYTES+TAG_BYTES)
            return ByteArrayOutputStream(ciphertext.size + 32).also { output ->
                DataOutputStream(output).use {
                    it.writeInt(MAGIC); it.writeInt(VERSION)
                    it.writeInt(iv.size); it.write(iv)
                    it.writeInt(ciphertext.size); it.write(ciphertext)
                }
            }.toByteArray()
        } finally { ciphertext.fill(0) }
    }

    private fun decrypt(sealed: ByteArray): ByteArray {
        return DataInputStream(ByteArrayInputStream(sealed)).use { data ->
            require(data.readInt() == MAGIC && data.readInt() == VERSION)
            require(data.readInt() == IV_BYTES)
            val iv = ByteArray(IV_BYTES); data.readFully(iv)
            val count = data.readInt()
            require(count in TAG_BYTES+1..GrapseeIdentitySessionCodec.MAX_PAYLOAD_BYTES+TAG_BYTES)
            val ciphertext = ByteArray(count)
            try {
                data.readFully(ciphertext)
                require(data.read() == -1)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                // Never generate a replacement key to decrypt an existing record.
                cipher.init(Cipher.DECRYPT_MODE, requireNotNull(existingKey()), GCMParameterSpec(TAG_BITS, iv))
                cipher.updateAAD(AAD)
                cipher.doFinal(ciphertext)
            } finally { ciphertext.fill(0); iv.fill(0) }
        }
    }

    /**
     * Returns the valid session only. Expired/corrupt/missing-key records trigger
     * invalidation and best-effort deletion, requiring fresh sign-in.
     */
    fun load(nowEpochMillis: Long = System.currentTimeMillis()): GrapseeIdentitySession? = synchronized(LOCK) {
        if (suspended || pendingRemovalLocked()) return@synchronized null
        var sealed: ByteArray? = null
        var plaintext: ByteArray? = null
        try {
            sealed = storage.openRead().use(::readBounded)
            plaintext = decrypt(sealed)
            val session = GrapseeIdentitySessionCodec.decode(plaintext, nowEpochMillis)
            if (session == null && !clearLocked()) markRemovalLocked()
            session
        } catch (_: FileNotFoundException) {
            if (!clearLocked()) markRemovalLocked()
            null
        } catch (_: Exception) {
            if (!clearLocked()) markRemovalLocked()
            null
        } finally {
            sealed?.fill(0)
            plaintext?.fill(0)
        }
    }

    /**
     * Atomic replacement after a fresh authenticated sign-in. Failure invalidates any old
     * session rather than restoring the previous account. Caller must retain no usable
     * authenticated state when this returns false.
     */
    fun save(session: GrapseeIdentitySession, nowEpochMillis: Long = System.currentTimeMillis()): Boolean = synchronized(LOCK) {
        if (pendingRemovalLocked()) return@synchronized false
        val payload = GrapseeIdentitySessionCodec.encode(session, nowEpochMillis)
        if (payload == null) { if(!clearLocked()) markRemovalLocked(); return@synchronized false }
        suspended = true
        var sealed: ByteArray? = null
        try {
            sealed = encrypt(payload)
            val out = storage.startWrite()
            try {
                out.write(sealed)
                // finishWrite fsyncs and atomically replaces the base file.
                storage.finishWrite(out)
                // Android AtomicFile reports some failures via logs rather than throwing.
                // Verify exact committed ciphertext before making the session available.
                val readback = storage.openRead().use(::readBounded)
                try { require(readback.contentEquals(sealed)) } finally { readback.fill(0) }
            } catch (e: Exception) {
                runCatching { storage.failWrite(out) }
                throw e
            }
            suspended = false
            true
        } catch (_: Exception) {
            if(!clearLocked()) markRemovalLocked()
            false
        } finally {
            payload.fill(0)
            sealed?.fill(0)
        }
    }

    /**
     * Local unlink. Attempts both removals, including AtomicFile's backup/staged siblings.
     * True only when both the file and alias are confirmed absent. No network/revocation
     * is performed here; that is the separately authorized identity bridge's responsibility.
     */
    fun hasPendingRemoval(): Boolean = synchronized(LOCK) { pendingRemovalLocked() }

    private fun pendingRemovalLocked(): Boolean = removalPending ||
        runCatching { removalMarker.exists() }.getOrDefault(true)

    private fun markRemovalLocked() {
        removalPending = true
        suspended = true
        // Constant marker only; no credentials or user data. If the disk itself fails,
        // keep this process blocked and still attempt both existing storage deletions.
        runCatching {
            java.io.FileOutputStream(removalMarker).use { out ->
                out.write(1); out.fd.sync()
            }
        }
    }

    fun clear(): Boolean = synchronized(LOCK) {
        markRemovalLocked()
        if (!clearLocked()) return@synchronized false
        val removed = runCatching { !removalMarker.exists() || removalMarker.delete() }.getOrDefault(false)
        if (!removed || removalMarker.exists()) return@synchronized false
        removalPending = false
        true
    }

    private fun clearLocked(): Boolean {
        suspended = true
        val files = runCatching {
            storage.delete()
            val siblings = listOf(base, File(base.path + ".bak"), File(base.path + ".new"))
            siblings.forEach { if (it.exists()) it.delete() }
            siblings.none { it.exists() }
        }.getOrDefault(false)
        val key = runCatching {
            val store = keyStore()
            if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
            !store.containsAlias(ALIAS)
        }.getOrDefault(false)
        return files && key
    }
}
