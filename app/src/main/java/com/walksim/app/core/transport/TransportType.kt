package com.walksim.app.core.transport

import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class TransportType(val id: String, val name: String? = null, val enabled: Boolean = true) {
    val builtin: Boolean get() = name == null
}

object TransportTypes {
    const val WALK = "walk"
    const val BIKE = "bike"
    const val JOG = "jog"

    val DEFAULT: List<TransportType> = listOf(WALK, JOG, BIKE).map { TransportType(it) }

    private val json = Json { ignoreUnknownKeys = true }

    fun newId(): String = "c_" + UUID.randomUUID().toString().replace("-", "").take(10)

    fun encode(types: List<TransportType>): String = json.encodeToString(types)

    fun decode(text: String?): List<TransportType> {
        if (text.isNullOrBlank()) return DEFAULT
        val types = runCatching { json.decodeFromString<List<TransportType>>(text) }.getOrNull() ?: return DEFAULT
        val order = DEFAULT.map { it.id }
        return types.filter { it.builtin && it.id in order }.sortedBy { order.indexOf(it.id) } + types.filter { !it.builtin }
    }

    fun withDefaultsRestored(types: List<TransportType>): List<TransportType> {
        val byId = types.associateBy { it.id }
        val builtins = DEFAULT.map { d -> byId[d.id]?.copy(enabled = true) ?: d }
        return builtins + types.filter { !it.builtin }
    }
}
