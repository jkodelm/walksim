package com.walksim.app.core.backup

import com.walksim.app.core.geo.LatLon
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object BackupCodec {
    const val FORMAT = "walksim-backup"
    const val VERSION = 1
    private const val MANIFEST = "manifest.json"
    private const val DATA = "data.bin"
    private const val MEDIA = "media/"

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val SAFE_NAME = Regex("^[A-Za-z0-9_-]{1,80}\\.(jpg|jpeg|png|webp)$")

    fun isSafeMediaName(name: String): Boolean = SAFE_NAME.matches(name)

    fun write(
        out: OutputStream,
        data: BackupData,
        center: LatLon,
        openMedia: (String) -> InputStream?,
        random: SecureRandom = SecureRandom(),
        iterations: Int = EncryptionV1.DEFAULT_ITERATIONS,
    ) {
        val kdf = EncryptionV1.newKdf(random, iterations)
        val keys = EncryptionV1.keys(center, kdf)
        val manifest = BackupManifest(
            format = FORMAT, version = VERSION, createdAt = 0, circleRadiusM = 0,
            algo = EncryptionV1.ALGO, kdf = kdf, check = keys.check,
        )
        val payload = json.encodeToString(BackupPayload.of(data)).toByteArray(Charsets.UTF_8)
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(DATA))
            zip.write(EncryptionV1.sealData(keys.aead, payload, random))
            zip.closeEntry()
            for (name in data.mediaFiles().sorted()) {
                if (!isSafeMediaName(name)) continue
                val input = openMedia(name) ?: continue
                input.use {
                    zip.putNextEntry(ZipEntry(MEDIA + name))
                    EncryptionV1.sealMedia(keys.aead, name, it, zip, random)
                    zip.closeEntry()
                }
            }
        }
    }

    class WrongCenter : IOException("Backup made with another center point")

    class Decoded(val data: BackupData, val keyIndex: Int, val mediaKey: SecretKeySpec)

    fun readData(input: InputStream, center: LatLon): BackupData = readData(input, listOf(center)).data

    fun readData(input: InputStream, centers: List<LatLon>): Decoded {
        var manifest: BackupManifest? = null
        var sealed: ByteArray? = null
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    when (e.name) {
                        MANIFEST -> manifest = json.decodeFromString(zip.readBytes().toString(Charsets.UTF_8))
                        DATA -> sealed = zip.readBytes()
                    }
                }
            }
        } catch (e: SerializationException) {
            throw IOException("Unsupported or damaged backup", e)
        }
        val m = manifest ?: throw IOException("Not a Walking Simulator backup (manifest missing)")
        if (m.format != FORMAT || m.algo != EncryptionV1.ALGO) throw IOException("Unsupported backup")
        val kdf = m.kdf ?: throw IOException("Backup key parameters missing")
        val body = sealed ?: throw IOException("Unsupported or damaged backup")
        var keyIndex = -1
        var keys: EncryptionV1.Keys? = null
        for ((i, center) in centers.withIndex()) {
            val k = EncryptionV1.keys(center, kdf)
            if (k.check == m.check) {
                keyIndex = i
                keys = k
                break
            }
        }
        val found = keys ?: throw WrongCenter()
        val payload = try {
            json.decodeFromString<BackupPayload>(EncryptionV1.openData(found.aead, body).toString(Charsets.UTF_8))
        } catch (e: SerializationException) {
            throw IOException("Unsupported or damaged backup", e)
        }
        return Decoded(sanitize(payload.toData()), keyIndex, found.aead)
    }

    private fun sanitize(d: BackupData) = d.copy(
        pins = d.pins.map { it.copy(photo = it.photo?.takeIf(::isSafeMediaName)) },
        destinations = d.destinations.map { it.copy(photo = it.photo?.takeIf(::isSafeMediaName)) },
        photos = d.photos.filter { isSafeMediaName(it.file) },
    )

    fun extractMedia(input: InputStream, wanted: Set<String>, key: SecretKeySpec, sink: (name: String, data: InputStream) -> Unit) {
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory || !e.name.startsWith(MEDIA)) continue
                val name = e.name.removePrefix(MEDIA)
                if (isSafeMediaName(name) && name in wanted) sink(name, ByteArrayInputStream(EncryptionV1.openMedia(key, name, zip)))
            }
        }
    }
}
