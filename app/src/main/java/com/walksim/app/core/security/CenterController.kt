package com.walksim.app.core.security

import com.walksim.app.core.geo.LatLon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class CenterController(private val vault: CenterVault) {
    private val _center = MutableStateFlow(vault.load())
    val center: StateFlow<LatLon?> = _center.asStateFlow()

    fun set(center: LatLon) {
        vault.save(center)
        _center.value = center
    }

    fun moveToParis() {
        val old = _center.value ?: return set(PARIS)
        replace(PARIS, PastCenter(old, 1.0, 0.0, 0.0), 1.0, 0.0, 0.0)
    }

    fun rekey(new: LatLon, scale: Double, dx: Double, dy: Double) {
        val old = _center.value ?: return set(new)
        replace(new, PastCenter(old, scale, dx, dy), scale, dx, dy)
    }

    private fun replace(new: LatLon, past: PastCenter, scale: Double, dx: Double, dy: Double) {
        val history = vault.loadHistory()
            .filter { it.key != past.key && it.key != new }
            .map { it.then(scale, dx, dy) } + past
        vault.save(new, history.takeLast(MAX_HISTORY))
        _center.value = new
    }

    fun keys(): List<PastCenter> {
        val current = _center.value ?: return emptyList()
        return listOf(PastCenter(current, 1.0, 0.0, 0.0)) + vault.loadHistory().asReversed()
    }

    fun clear() {
        vault.clear()
        _center.value = null
    }

    companion object {
        val PARIS = LatLon(48.8566, 2.3522)
        private const val MAX_HISTORY = 50
    }
}
