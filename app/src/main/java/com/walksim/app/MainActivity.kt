package com.walksim.app

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.data.UiMessage
import com.walksim.app.data.prefs.ThemeMode
import com.walksim.app.ui.AppRoot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val container get() = (application as WalkSimApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySystemBars(container.settings.current.theme, false)
        lifecycleScope.launch {
            container.settings.settings.map { it.keepScreenOn }.distinctUntilChanged().collect { on ->
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        lifecycleScope.launch {
            container.settings.settings
                .map { it.theme }
                .distinctUntilChanged()
                .collect { theme -> applySystemBars(theme, false) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.tracking.gpsEnabled.collect { on -> if (on) container.tracking.startIfAllowed(this@MainActivity) }
            }
        }
        handleOpenTab(intent)
        if (savedInstanceState == null) handleSharedImage(intent)
        setContent { AppRoot(container) }
    }

    override fun onStart() {
        super.onStart()
        container.tracking.startIfAllowed(this)
        container.tracking.refreshPermissions(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBars(container.settings.current.theme, false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedImage(intent)
        handleOpenTab(intent)
    }

    private fun handleOpenTab(intent: Intent) {
        when (intent.getStringExtra(EXTRA_OPEN_TAB)) {
            TAB_MAP -> container.requestOpenMapTab()
        }
    }

    private fun handleSharedImage(intent: Intent) {
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (uris.isEmpty()) return
        intent.action = null
        lifecycleScope.launch {
            val center = container.center.value
            if (center == null) {
                container.post(UiMessage.Info(R.string.shared_photo_no_center))
                return@launch
            }
            val projection = LocalProjection(center)
            var count = 0
            container.withBusy(R.string.busy_importing_photos) {
                val anchor = container.recorder.currentAnchor()
                uris.forEach { uri -> if (runCatching { container.photos.importExternal(uri, projection, anchor) }.getOrNull() != null) count++ }
            }
            container.post(if (count > 0) UiMessage.Count(R.plurals.import_photos_done, count) else UiMessage.Info(R.string.import_photos_none))
        }
    }

    private fun applySystemBars(theme: ThemeMode, background: Boolean) {
        val dark = when (theme) {
            ThemeMode.SYSTEM -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        val barColor = if (background) {
            (if (dark) darkColorScheme() else lightColorScheme()).background.toArgb()
        } else {
            Color.TRANSPARENT
        }
        val style = if (dark) SystemBarStyle.dark(barColor) else SystemBarStyle.light(barColor, barColor)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        window.setBackgroundDrawable(ColorDrawable((if (dark) darkColorScheme() else lightColorScheme()).background.toArgb()))
    }

    companion object {
        const val EXTRA_OPEN_TAB = "open_tab"
        const val TAB_MAP = "map"
    }
}
