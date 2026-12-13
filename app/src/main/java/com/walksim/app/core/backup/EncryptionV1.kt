package com.walksim.app.core.backup

import com.walksim.app.core.geo.LatLon
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object EncryptionV1 {
    const val ALGO = 1

    const val KDF_NAME = "pbkdf2-hmac-sha256"
    const val DEFAULT_ITERATIONS = 600_000
    private const val MAX_ITERATIONS = 20_000_000
    private const val SALT_BYTES = 16
    private const val KEY_PREFIX = "walksim-backup-v1:"
    private const val CHECK_BYTES = 16
    private const val KEY_LABEL = "aead-v2"

    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val DATA_AAD = "walksim-v2:data"
    private const val MEDIA_AAD = "walksim-v2:media:"

    fun newKdf(random: SecureRandom, iterations: Int): BKdf {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        return BKdf(KDF_NAME, iterations, Base64.getEncoder().encodeToString(salt))
    }

    private fun canonicalCenter(center: LatLon): String =
        String.format(Locale.ROOT, "%.6f,%.6f", center.lat, center.lon)

    private fun master(center: LatLon, kdf: BKdf): ByteArray {
        if (kdf.name != KDF_NAME) throw IOException("Unknown key derivation: ${kdf.name}")
        if (kdf.iterations !in 1..MAX_ITERATIONS) throw IOException("Invalid key derivation parameters")
        val salt = runCatching { Base64.getDecoder().decode(kdf.salt) }.getOrNull() ?: throw IOException("Invalid salt")
        val password = (KEY_PREFIX + canonicalCenter(center)).toCharArray()
        val spec = PBEKeySpec(password, salt, kdf.iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun expand(prk: ByteArray, label: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        mac.update(label.toByteArray(Charsets.UTF_8))
        mac.update(1.toByte())
        return mac.doFinal()
    }

    class Keys(val check: String, val aead: SecretKeySpec)

    fun keys(center: LatLon, kdf: BKdf): Keys {
        val master = master(center, kdf)
        return try {
            Keys(
                check = Base64.getEncoder().encodeToString(expand(master, "check").copyOf(CHECK_BYTES)),
                aead = SecretKeySpec(expand(master, KEY_LABEL), "AES"),
            )
        } finally {
            master.fill(0)
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, iv: ByteArray, aad: String): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, iv))
            updateAAD(aad.toByteArray(Charsets.UTF_8))
        }

    fun sealData(key: SecretKeySpec, plain: ByteArray, random: SecureRandom): ByteArray {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        return iv + cipher(Cipher.ENCRYPT_MODE, key, iv, DATA_AAD).doFinal(plain)
    }

    fun openData(key: SecretKeySpec, sealed: ByteArray): ByteArray {
        if (sealed.size < IV_BYTES) throw IOException("Damaged backup")
        return try {
            cipher(Cipher.DECRYPT_MODE, key, sealed.copyOf(IV_BYTES), DATA_AAD).doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
        } catch (e: GeneralSecurityException) {
            throw IOException("Damaged backup", e)
        }
    }

    fun sealMedia(key: SecretKeySpec, name: String, input: InputStream, out: OutputStream, random: SecureRandom) {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        out.write(iv)
        CipherOutputStream(NonClosing(out), cipher(Cipher.ENCRYPT_MODE, key, iv, MEDIA_AAD + name)).use { input.copyTo(it) }
    }

    fun openMedia(key: SecretKeySpec, name: String, input: InputStream): ByteArray {
        val iv = ByteArray(IV_BYTES)
        var read = 0
        while (read < IV_BYTES) {
            val n = input.read(iv, read, IV_BYTES - read)
            if (n < 0) throw IOException("Damaged photo in backup")
            read += n
        }
        return try {
            cipher(Cipher.DECRYPT_MODE, key, iv, MEDIA_AAD + name).doFinal(input.readBytes())
        } catch (e: GeneralSecurityException) {
            throw IOException("Damaged photo in backup", e)
        }
    }

    private class NonClosing(private val out: OutputStream) : OutputStream() {
        override fun write(b: Int) = out.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun flush() = out.flush()
        override fun close() = out.flush()
    }
}
