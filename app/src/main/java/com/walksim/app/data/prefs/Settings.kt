package com.walksim.app.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.walksim.app.core.explore.CircleProgress
import com.walksim.app.core.kv.KeyValueStore
import com.walksim.app.core.tabs.TabConfig
import com.walksim.app.core.tabs.TabConfig.Companion.hiddenCsv
import com.walksim.app.core.tabs.TabConfig.Companion.orderCsv
import com.walksim.app.core.tracking.FilterConfig
import com.walksim.app.core.transport.TransportType
import com.walksim.app.core.transport.TransportTypes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class PathRange(val days: Int?) { OFF(null), TODAY(1), WEEK(7), MONTH(30), ALL(null) }

enum class MapStyle { MAPNIK, TOPO, CYCLE }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Layers(
    val paths: PathRange = PathRange.ALL,
    val explored: Boolean = true,
    val circle: Boolean = true,
    val pins: Boolean = true,
    val destinations: Boolean = true,
    val photos: Boolean = true,
)

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val pathColor: Int = Palette.DEFAULT_PATH,
    val exploredColor: Int = Palette.DEFAULT_EXPLORED,
    val appColor: Int = Palette.DEFAULT_APP,
    val customColors: List<Int> = emptyList(),
    val mapStyle: MapStyle = MapStyle.MAPNIK,
    val tabs: TabConfig = TabConfig.DEFAULT,
    val keepScreenOn: Boolean = false,
    val followUser: Boolean = true,
    val backgroundTracking: Boolean = true,
    val trackingPaused: Boolean = false,
    val lastSessionEndedByUser: Boolean = false,
    val bridgeMinutes: Int = FilterConfig.DEFAULT_BRIDGE_MINUTES,
    val vibrateOnCircle: Boolean = true,
    val vibrateOnDestination: Boolean = true,
    val bridgePathsSolid: Boolean = false,
    val circleRadiusM: Int = CircleProgress.DEFAULT_RADIUS_M,
    val circleAnnouncedRadius: Int? = null,
    val discoveryWidthM: Int = DEFAULT_DISCOVERY_WIDTH_M,
    val layers: Layers = Layers(),
    val photosAsGrid: Boolean = true,
    val onboarded: Boolean = false,
    val statusBarBackground: Boolean = false,
    val savePhotosFolderUri: String? = null,
    val savePhotosFolderEnabled: Boolean = false,
    val useMiles: Boolean = false,
    val use24h: Boolean = true,
    val transportTypes: List<TransportType> = TransportTypes.DEFAULT,
    val statsActiveDaysOnly: Boolean = false,
) {
    val filterConfig: FilterConfig get() = FilterConfig.forBridgeMinutes(bridgeMinutes)

    companion object {
        const val DEFAULT_DISCOVERY_WIDTH_M = 25
        const val MIN_DISCOVERY_WIDTH_M = 10
        const val MAX_DISCOVERY_WIDTH_M = 200
    }
}

object Palette {
    const val DEFAULT_PATH = 0xFF2F6FED.toInt()
    const val DEFAULT_EXPLORED = 0xFF30A46C.toInt()
    const val DEFAULT_APP = 0xFF2F6FED.toInt()
    val presets = listOf(
        0xFF2F6FED.toInt(),
        0xFFE5484D.toInt(),
        0xFF30A46C.toInt(),
        0xFFF76B15.toInt(),
        0xFF8E4EC6.toInt(),
        0xFF12A594.toInt(),
        0xFF1C1C1C.toInt(),
    )
    const val MAX_CUSTOM = 6
}

class SettingsStore(private val kv: KeyValueStore) {
    private val state = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = state.asStateFlow()

    val current: AppSettings get() = state.value

    fun update(transform: (AppSettings) -> AppSettings) {
        state.update(transform)
        write(state.value)
    }

    fun updateLayers(transform: (Layers) -> Layers) = update { it.copy(layers = transform(it.layers)) }

    fun addCustomColor(argb: Int) = update {
        if (argb in Palette.presets) it
        else it.copy(customColors = (listOf(argb) + it.customColors.filter { c -> c != argb }).take(Palette.MAX_CUSTOM))
    }

    fun resetData() = update {
        it.copy(
            circleRadiusM = CircleProgress.DEFAULT_RADIUS_M,
            circleAnnouncedRadius = null,
            lastSessionEndedByUser = true,
            layers = Layers(),
        )
    }
    private fun read(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = enumOr(kv.getString("theme"), d.theme),
            pathColor = kv.getInt("pathColor", d.pathColor),
            exploredColor = kv.getInt("exploredColor", d.exploredColor),
            appColor = kv.getInt("appColor", d.appColor),
            customColors = kv.getString("customColors").orEmpty().split(',').mapNotNull { it.trim().toLongOrNull()?.toInt() },
            mapStyle = enumOr(kv.getString("mapStyle"), d.mapStyle),
            tabs = TabConfig.parse(kv.getString("tabs.order"), kv.getString("tabs.hidden")),
            keepScreenOn = kv.getBoolean("keepScreenOn", d.keepScreenOn),
            followUser = kv.getBoolean("followUser", d.followUser),
            backgroundTracking = kv.getBoolean("backgroundTracking", d.backgroundTracking),
            trackingPaused = kv.getBoolean("trackingPaused", d.trackingPaused),
            lastSessionEndedByUser = kv.getBoolean("lastSessionEndedByUser", d.lastSessionEndedByUser),
            bridgeMinutes = kv.getInt("bridgeMinutes", d.bridgeMinutes).coerceIn(0, FilterConfig.MAX_BRIDGE_MINUTES),
            vibrateOnCircle = kv.getBoolean("vibrateOnCircle", d.vibrateOnCircle),
            vibrateOnDestination = kv.getBoolean("vibrateOnDestination", d.vibrateOnDestination),
            bridgePathsSolid = kv.getBoolean("bridgePathsSolid", d.bridgePathsSolid),
            circleRadiusM = CircleProgress.clampRadius(kv.getInt("circleRadiusM", d.circleRadiusM), kv.getBoolean("useMiles", d.useMiles)),
            circleAnnouncedRadius = kv.getInt("circleAnnouncedRadius", -1).takeIf { it > 0 },
            discoveryWidthM = kv.getInt("discoveryWidthM", d.discoveryWidthM)
                .coerceIn(AppSettings.MIN_DISCOVERY_WIDTH_M, AppSettings.MAX_DISCOVERY_WIDTH_M),
            layers = Layers(
                paths = enumOr(kv.getString("layer.paths"), d.layers.paths),
                explored = kv.getBoolean("layer.explored", d.layers.explored),
                circle = kv.getBoolean("layer.circle", d.layers.circle),
                pins = kv.getBoolean("layer.pins", d.layers.pins),
                destinations = kv.getBoolean("layer.destinations", d.layers.destinations),
                photos = kv.getBoolean("layer.photos", kv.getBoolean("layer.pictures", d.layers.photos)),
            ),
            photosAsGrid = kv.getBoolean("photosAsGrid", d.photosAsGrid),
            onboarded = kv.getBoolean("onboarded", d.onboarded),
            statusBarBackground = kv.getBoolean("statusBarBackground", d.statusBarBackground),
            savePhotosFolderUri = kv.getString("savePhotosFolderUri"),
            savePhotosFolderEnabled = kv.getBoolean("savePhotosFolderEnabled", d.savePhotosFolderEnabled),
            useMiles = kv.getBoolean("useMiles", d.useMiles),
            use24h = kv.getBoolean("use24h", d.use24h),
            transportTypes = TransportTypes.decode(kv.getString("transportTypes")),
            statsActiveDaysOnly = kv.getBoolean("statsActiveDaysOnly", d.statsActiveDaysOnly),
        )
    }

    private fun write(s: AppSettings) {
        kv.edit {
            putString("theme", s.theme.name)
            putInt("pathColor", s.pathColor)
            putInt("exploredColor", s.exploredColor)
            putInt("appColor", s.appColor)
            putString("customColors", s.customColors.joinToString(","))
            putString("mapStyle", s.mapStyle.name)
            putString("tabs.order", s.tabs.orderCsv())
            putString("tabs.hidden", s.tabs.hiddenCsv())
            putBoolean("keepScreenOn", s.keepScreenOn)
            putBoolean("followUser", s.followUser)
            putBoolean("backgroundTracking", s.backgroundTracking)
            putBoolean("trackingPaused", s.trackingPaused)
            putBoolean("lastSessionEndedByUser", s.lastSessionEndedByUser)
            putInt("bridgeMinutes", s.bridgeMinutes)
            putBoolean("vibrateOnCircle", s.vibrateOnCircle)
            putBoolean("vibrateOnDestination", s.vibrateOnDestination)
            putBoolean("bridgePathsSolid", s.bridgePathsSolid)
            putInt("circleRadiusM", s.circleRadiusM)
            putInt("circleAnnouncedRadius", s.circleAnnouncedRadius ?: -1)
            putInt("discoveryWidthM", s.discoveryWidthM)
            putString("layer.paths", s.layers.paths.name)
            putBoolean("layer.explored", s.layers.explored)
            putBoolean("layer.circle", s.layers.circle)
            remove("layer.centerDot")
            putBoolean("layer.pins", s.layers.pins)
            putBoolean("layer.destinations", s.layers.destinations)
            putBoolean("layer.photos", s.layers.photos)
            remove("layer.pictures")
            remove("layer.unexplored")
            putBoolean("photosAsGrid", s.photosAsGrid)
            putBoolean("onboarded", s.onboarded)
            remove("centerPointShiftLat")
            remove("centerPointShiftLng")
            putBoolean("statusBarBackground", s.statusBarBackground)
            putString("savePhotosFolderUri", s.savePhotosFolderUri)
            putBoolean("savePhotosFolderEnabled", s.savePhotosFolderEnabled)
            putBoolean("useMiles", s.useMiles)
            putBoolean("use24h", s.use24h)
            putString("transportTypes", TransportTypes.encode(s.transportTypes))
            putBoolean("statsActiveDaysOnly", s.statsActiveDaysOnly)
        }
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

    companion object {
        const val PREFS = "walksim_settings"

        fun create(context: Context) = SettingsStore(SharedPrefsStore(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)))
    }
}

class SharedPrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun getInt(key: String, default: Int) = prefs.getInt(key, default)
    override fun getLong(key: String, default: Long) = prefs.getLong(key, default)
    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)
    override fun contains(key: String) = prefs.contains(key)

    override fun edit(sync: Boolean, block: KeyValueStore.Editor.() -> Unit) {
        val e = prefs.edit()
        object : KeyValueStore.Editor {
            override fun putString(key: String, value: String?) { e.putString(key, value) }
            override fun putInt(key: String, value: Int) { e.putInt(key, value) }
            override fun putLong(key: String, value: Long) { e.putLong(key, value) }
            override fun putBoolean(key: String, value: Boolean) { e.putBoolean(key, value) }
            override fun remove(key: String) { e.remove(key) }
            override fun clear() { e.clear() }
        }.block()
        if (sync) e.commit() else e.apply()
    }
}
