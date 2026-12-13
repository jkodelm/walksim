package com.walksim.app.data.tiles

import android.content.Context
import com.walksim.app.BuildConfig
import com.walksim.app.data.prefs.MapStyle
import java.io.File
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.tileprovider.tilesource.XYTileSource

object Tiles {
    val USER_AGENT = "WalkingSimulator/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID})"

    private val policy = TileSourcePolicy(
        2,
        TileSourcePolicy.FLAG_NO_BULK or TileSourcePolicy.FLAG_NO_PREVENTIVE or
            TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL or TileSourcePolicy.FLAG_USER_AGENT_NORMALIZED,
    )

    private val CYCLOSM = XYTileSource(
        "CyclOSM", 0, 20, 256, ".png",
        arrayOf(
            "https://a.tile-cyclosm.openstreetmap.fr/cyclosm/",
            "https://b.tile-cyclosm.openstreetmap.fr/cyclosm/",
            "https://c.tile-cyclosm.openstreetmap.fr/cyclosm/",
        ),
        "© OpenStreetMap contributors, CyclOSM",
        policy,
    )

    fun source(style: MapStyle): OnlineTileSourceBase = when (style) {
        MapStyle.MAPNIK -> TileSourceFactory.MAPNIK
        MapStyle.TOPO -> TileSourceFactory.OpenTopo
        MapStyle.CYCLE -> CYCLOSM
    }

    private fun baseDir(context: Context) = File(context.noBackupFilesDir, "osmdroid")

    fun init(context: Context) {
        val base = baseDir(context).apply { mkdirs() }
        val cache = File(base, "tiles").apply { mkdirs() }
        val prefs = context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("osmdroid.basePath", base.absolutePath)
            .putString("osmdroid.cachePath", cache.absolutePath)
            .putString("osmdroid.userAgentValue", USER_AGENT)
            .commit()
        Configuration.getInstance().apply {
            load(context, prefs)
            osmdroidBasePath = base
            osmdroidTileCache = cache
            userAgentValue = USER_AGENT
        }
    }

    fun cacheSizeBytes(context: Context): Long =
        baseDir(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun wipeCache(context: Context) {
        runCatching {
            SqlTileWriter().apply {
                purgeCache()
                refreshDb()
            }
        }
        baseDir(context).deleteRecursively()
        init(context)
    }
}
