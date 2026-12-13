package com.walksim.app.core.security

import com.walksim.app.core.geo.LatLon
import com.walksim.app.core.kv.KeyValueStore
import java.nio.ByteBuffer
import java.util.Base64

interface CenterCipher {
    fun hasKey(alias: String): Boolean
    fun encrypt(alias: String, plain: ByteArray): Pair<ByteArray, ByteArray>
    fun decrypt(alias: String, iv: ByteArray, data: ByteArray): ByteArray
    fun deleteKey(alias: String)
}

data class PastCenter(val key: LatLon, val scale: Double, val dx: Double, val dy: Double) {
    fun then(scale2: Double, dx2: Double, dy2: Double) = PastCenter(key, scale * scale2, dx * scale2 + dx2, dy + dy2)

    companion object {
        const val BYTES = 40
    }
}

class CenterVault(private val store: KeyValueStore, private val cipher: CenterCipher) {
    fun load(): LatLon? = runCatching { read(ALIAS) }.getOrNull()

    private fun read(alias: String): LatLon? {
        val iv = store.getString(KEY_IV) ?: return null
        val data = store.getString(KEY_DATA) ?: return null
        if (!cipher.hasKey(alias)) return null
        val plain = ByteBuffer.wrap(cipher.decrypt(alias, b64d(iv), b64d(data)))
        return LatLon(plain.double, plain.double)
    }

    fun loadHistory(): List<PastCenter> = runCatching {
        val iv = store.getString(KEY_HIST_IV) ?: return emptyList()
        val data = store.getString(KEY_HIST_DATA) ?: return emptyList()
        val plain = ByteBuffer.wrap(cipher.decrypt(ALIAS, b64d(iv), b64d(data)))
        List(plain.remaining() / PastCenter.BYTES) {
            PastCenter(LatLon(plain.double, plain.double), plain.double, plain.double, plain.double)
        }
    }.getOrDefault(emptyList())

    fun save(center: LatLon, history: List<PastCenter>? = null) {
        val plain = ByteBuffer.allocate(16).putDouble(center.lat).putDouble(center.lon).array()
        val (iv, data) = cipher.encrypt(ALIAS, plain)
        val hist = history?.let { list ->
            val buf = ByteBuffer.allocate(list.size * PastCenter.BYTES)
            list.forEach { buf.putDouble(it.key.lat).putDouble(it.key.lon).putDouble(it.scale).putDouble(it.dx).putDouble(it.dy) }
            cipher.encrypt(ALIAS, buf.array())
        }
        store.edit(sync = true) {
            putString(KEY_IV, b64e(iv))
            putString(KEY_DATA, b64e(data))
            if (hist != null) {
                putString(KEY_HIST_IV, b64e(hist.first))
                putString(KEY_HIST_DATA, b64e(hist.second))
            }
        }
    }

    fun clear() {
        store.edit(sync = true) { clear() }
        runCatching { cipher.deleteKey(ALIAS) }
    }

    private fun b64e(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun b64d(s: String) = Base64.getDecoder().decode(s)

    companion object {
        const val ALIAS = "walksim_center"
        private const val KEY_IV = "iv"
        private const val KEY_DATA = "data"
        private const val KEY_HIST_IV = "hist_iv"
        private const val KEY_HIST_DATA = "hist_data"
    }
}
