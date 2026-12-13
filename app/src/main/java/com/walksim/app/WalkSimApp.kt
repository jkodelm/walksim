package com.walksim.app

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.walksim.app.data.tiles.Tiles
import kotlinx.coroutines.flow.MutableStateFlow

class WalkSimApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Tiles.init(this)
        val visible = MutableStateFlow(false)
        container = AppContainer(this, visible)
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> visible.value = true
                Lifecycle.Event.ON_STOP -> {
                    visible.value = false
                    container.tracking.onAppBackground()
                }
                else -> Unit
            }
        })
    }
}
