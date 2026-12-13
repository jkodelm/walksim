package com.walksim.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.view.MotionEvent
import com.walksim.app.core.explore.CellKey
import com.walksim.app.core.explore.ExploredShapes
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.geo.Offset
import com.walksim.app.core.photos.MarkerClustering
import com.walksim.app.core.tracking.PathGeometry
import com.walksim.app.data.ExplorationRepository
import com.walksim.app.data.PathsRepository
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay

fun LocalProjection.geo(o: Offset): GeoPoint = toLatLon(o).let { GeoPoint(it.lat, it.lon) }
fun LocalProjection.geo(x: Double, y: Double): GeoPoint = toLatLon(x, y).let { GeoPoint(it.lat, it.lon) }

class OffsetTransform {
    val matrix = Matrix()
    private val src = FloatArray(6)
    private val dst = FloatArray(6)
    private val pt = Point()
    private val inverse = Matrix()
    private val tmp = FloatArray(2)

    val visible = RectF()

    var exact = false
        private set
    private var ax = 1.0
    private var bx = 0.0
    private var cy = 1.0
    private var by = 0.0
    private var lat0 = 0.0
    private var radPerM = 0.0

    fun sx(x: Float): Float = (ax * x + bx).toFloat()
    fun sy(y: Float): Float = (cy * mercator(lat0 + y * radPerM) + by).toFloat()

    fun update(p: Projection, local: LocalProjection) {
        val w = p.width.coerceAtLeast(1)
        val h = p.height.coerceAtLeast(1)
        val c = p.fromPixels(w / 2, h / 2) as GeoPoint
        val o = local.toOffset(c.latitude, c.longitude)
        val pxPerM = p.metersToPixels(1f).toDouble().coerceAtLeast(1e-6)
        val d = (max(w, h) / pxPerM).coerceIn(1.0, 2_000_000.0)
        fun put(i: Int, x: Double, y: Double) {
            src[2 * i] = x.toFloat()
            src[2 * i + 1] = y.toFloat()
            p.toPixels(local.geo(x, y), pt)
            dst[2 * i] = pt.x.toFloat()
            dst[2 * i + 1] = pt.y.toFloat()
        }
        put(0, o.x, o.y)
        put(1, o.x + d, o.y)
        put(2, o.x, o.y + d)
        matrix.setPolyToPoly(src, 0, dst, 0, 3)
        matrix.invert(inverse)
        visible.setEmpty()
        for ((sx, sy) in listOf(-w / 2f to -h / 2f, 1.5f * w to -h / 2f, -w / 2f to 1.5f * h, 1.5f * w to 1.5f * h)) {
            tmp[0] = sx; tmp[1] = sy
            inverse.mapPoints(tmp)
            if (visible.isEmpty) visible.set(tmp[0], tmp[1], tmp[0], tmp[1]) else visible.union(tmp[0], tmp[1])
        }
        fitExact(p, local, o.x, o.y, d)
        val span = 1.5 * h / pxPerM
        exact = listOf(o.y - span, o.y + span).any { y ->
            tmp[0] = o.x.toFloat(); tmp[1] = y.toFloat()
            matrix.mapPoints(tmp)
            abs(tmp[1] - sy(y.toFloat())) > MAX_ERROR_PX
        }
    }

    private fun fitExact(p: Projection, local: LocalProjection, ox: Double, oy: Double, d: Double) {
        lat0 = Math.toRadians(local.origin.lat)
        radPerM = 1.0 / LocalProjection.EARTH_RADIUS_M
        val far = (4 * d).coerceAtMost(4_000_000.0)
        p.toPixels(local.geo(ox, oy), pt)
        val px0 = pt.x.toDouble()
        val py0 = pt.y.toDouble()
        p.toPixels(local.geo(ox + far, oy), pt)
        ax = (pt.x - px0) / far
        bx = px0 - ax * ox
        val latC = lat0 + oy * radPerM
        val y2 = if (latC > 0) oy - far else oy + far
        p.toPixels(local.geo(ox, y2), pt)
        val m0 = mercator(latC)
        val m2 = mercator(lat0 + y2 * radPerM)
        cy = if (m2 != m0) (pt.y - py0) / (m2 - m0) else 0.0
        by = py0 - cy * m0
    }

    private fun mercator(lat: Double): Double {
        val l = lat.coerceIn(-MAX_LAT_RAD, MAX_LAT_RAD)
        return ln(tan(PI / 4 + l / 2))
    }

    fun mapInto(lines: List<FloatArray>, out: Path, closed: Boolean, minSize: Int = 2) {
        for (line in lines) {
            if (line.size < minSize) continue
            out.moveTo(sx(line[0]), sy(line[1]))
            if (line.size == 2) out.lineTo(sx(line[0]), sy(line[1]))
            var i = 2
            while (i < line.size) { out.lineTo(sx(line[i]), sy(line[i + 1])); i += 2 }
            if (closed) out.close()
        }
    }

    private companion object {
        const val MAX_ERROR_PX = 0.5f
        val MAX_LAT_RAD = Math.toRadians(LocalProjection.MAX_LAT)
    }
}

class ExploredOverlay : Overlay() {
    var local: LocalProjection? = null
    var shapes: ExplorationRepository.Shapes? = null
        set(value) {
            if (field !== value) { field = value; combinedKey = null }
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val transform = OffsetTransform()
    private val tilePaths = HashMap<Long, Path>()
    private var tilePathsVersion = -1L
    private val combined = Path().apply { fillType = Path.FillType.WINDING }
    private var combinedKey: String? = null
    private val exactPath = Path().apply { fillType = Path.FillType.WINDING }

    fun setColor(argb: Int) {
        paint.color = (argb and 0x00FFFFFF) or (FILL_ALPHA shl 24)
    }

    override fun draw(c: Canvas, p: Projection) {
        val s = shapes ?: return
        val l = local ?: return
        if (!isEnabled || s.tiles.isEmpty()) return
        transform.update(p, l)
        val lod = ExploredShapes.lodForZoom(p.zoomLevel)
        if (tilePathsVersion != s.version) {
            tilePaths.clear()
            tilePathsVersion = s.version
        }
        val tileSize = (ExploredShapes.TILE_CELLS * s.grid.cellSizeM).toFloat()
        val v = transform.visible
        val tx0 = floor(v.left / tileSize).toInt() - 1
        val tx1 = floor(v.right / tileSize).toInt() + 1
        val ty0 = floor(v.top / tileSize).toInt() - 1
        val ty1 = floor(v.bottom / tileSize).toInt() + 1
        val key = "${s.version}:$lod:$tx0:$tx1:$ty0:$ty1"
        if (key != combinedKey) {
            combined.rewind()
            val spanX = tx1.toLong() - tx0
            val spanY = ty1.toLong() - ty0
            if (spanX * spanY > s.tiles.size) {
                for ((tile, shape) in s.tiles) {
                    val tx = CellKey.ix(tile)
                    val ty = CellKey.iy(tile)
                    if (tx in tx0..tx1 && ty in ty0..ty1) combined.addPath(pathFor(tile, shape, lod))
                }
            } else {
                for (tx in tx0..tx1) for (ty in ty0..ty1) {
                    val tile = CellKey.of(tx, ty)
                    val shape = s.tiles[tile] ?: continue
                    combined.addPath(pathFor(tile, shape, lod))
                }
            }
            combinedKey = key
        }
        if (transform.exact) {
            exactPath.rewind()
            for (tx in visibleTiles(s, tx0, tx1, ty0, ty1)) transform.mapInto(s.tiles.getValue(tx).lods[lod], exactPath, closed = true, minSize = 6)
            c.drawPath(exactPath, paint)
            return
        }
        c.save()
        c.concat(transform.matrix)
        c.drawPath(combined, paint)
        c.restore()
    }

    private fun visibleTiles(s: ExplorationRepository.Shapes, tx0: Int, tx1: Int, ty0: Int, ty1: Int): List<Long> =
        s.tiles.keys.filter { tile -> CellKey.ix(tile) in tx0..tx1 && CellKey.iy(tile) in ty0..ty1 }

    private fun pathFor(tile: Long, shape: ExploredShapes.TileShape, lod: Int): Path =
        tilePaths.getOrPut(tile * 4 + lod) {
            Path().apply {
                fillType = Path.FillType.WINDING
                for (ring in shape.lods[lod]) {
                    if (ring.size < 6) continue
                    moveTo(ring[0], ring[1])
                    var i = 2
                    while (i < ring.size) { lineTo(ring[i], ring[i + 1]); i += 2 }
                    close()
                }
            }
        }

    companion object {
        const val FILL_ALPHA = 0x59
    }
}

class PathsOverlay(density: Float) : Overlay() {
    var local: LocalProjection? = null
    var data: PathsRepository.MapPaths? = null
    var geometry: PathGeometry? = null
    var bridgeSolid: Boolean = false
    private val transform = OffsetTransform()
    private val solidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.BUTT
        pathEffect = DashPathEffect(floatArrayOf(7f * density, 6f * density), 0f)
    }
    private var basePaths: Pair<Path, Path>? = null
    private var baseKey = -1L
    private var livePaths: Pair<Path, Path>? = null
    private var liveKey = -1L
    private var staticKey: PathGeometry? = null
    private val screen = Path()

    fun setColor(argb: Int) {
        solidPaint.color = argb
        bridgePaint.color = (argb and 0x00FFFFFF) or (0x99 shl 24)
    }

    override fun draw(c: Canvas, p: Projection) {
        val l = local ?: return
        if (!isEnabled) return
        transform.update(p, l)
        val d = data
        if (d != null) {
            if (d.baseVersion != baseKey) { basePaths = build(d.base); baseKey = d.baseVersion }
            if (d.version != liveKey) { livePaths = build(d.live); liveKey = d.version }
            if (transform.exact) {
                strokeExact(c, d.base)
                strokeExact(c, d.live)
            } else {
                basePaths?.let { stroke(c, it) }
                livePaths?.let { stroke(c, it) }
            }
        }
        val g = geometry
        if (g != null) {
            if (staticKey !== g) { basePaths = build(g); staticKey = g }
            if (transform.exact) strokeExact(c, g) else basePaths?.let { stroke(c, it) }
        }
    }

    private fun strokeExact(c: Canvas, g: PathGeometry) {
        screen.rewind()
        transform.mapInto(g.solid, screen, closed = false)
        c.drawPath(screen, solidPaint)
        if (g.bridges.isNotEmpty()) {
            screen.rewind()
            transform.mapInto(g.bridges, screen, closed = false)
            c.drawPath(screen, if (bridgeSolid) solidPaint else bridgePaint)
        }
    }

    private fun stroke(c: Canvas, paths: Pair<Path, Path>) {
        paths.first.transform(transform.matrix, screen)
        c.drawPath(screen, solidPaint)
        if (!paths.second.isEmpty) {
            paths.second.transform(transform.matrix, screen)
            c.drawPath(screen, if (bridgeSolid) solidPaint else bridgePaint)
        }
    }

    private fun build(g: PathGeometry): Pair<Path, Path> {
        val solid = Path()
        for (line in g.solid) {
            if (line.size < 2) continue
            solid.moveTo(line[0], line[1])
            if (line.size == 2) solid.lineTo(line[0], line[1])
            var i = 2
            while (i < line.size) { solid.lineTo(line[i], line[i + 1]); i += 2 }
        }
        val bridges = Path()
        for (b in g.bridges) {
            bridges.moveTo(b[0], b[1])
            bridges.lineTo(b[2], b[3])
        }
        return solid to bridges
    }
}

class CircleOverlay(private val density: Float) : Overlay() {
    var local: LocalProjection? = null
    var mapView: MapView? = null
    var radiusM: Int = 0
    private val transform = OffsetTransform()
    private val screen = Path()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }

    fun setColor(argb: Int) {
        stroke.color = argb
    }

    override fun draw(c: Canvas, p: Projection) {
        val l = local ?: return
        if (radiusM > 0 && isEnabled) {
            screen.rewind()
            for (i in 0..180) {
                val a = Math.toRadians(i * 2.0)
                val pt = Point()
                p.toPixels(l.geo(radiusM * sin(a), radiusM * cos(a)), pt)
                if (i == 0) screen.moveTo(pt.x.toFloat(), pt.y.toFloat()) else screen.lineTo(pt.x.toFloat(), pt.y.toFloat())
            }
            screen.close()
            c.drawPath(screen, stroke)
        }
    }
}

class PhotoOverlay(context: Context) : Overlay() {
    private val density = context.resources.displayMetrics.density
    var local: LocalProjection? = null
    var onPhoto: ((String) -> Unit)? = null
    var onCluster: ((List<String>, GeoPoint) -> Unit)? = null
    private var items: List<Pair<String, Offset>> = emptyList()
    private var clusters: List<Pair<List<String>, Offset>> = emptyList()
    private var clusteredZoom = -1.0
    private val icon: Bitmap = MarkerIcons.photo(density)
    private val transform = OffsetTransform()
    private val pos = FloatArray(2)
    private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 40, 40) }
    private val badgeRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 12f * density
        isFakeBoldText = true
    }

    fun setItems(list: List<Pair<String, Offset>>, mapView: MapView) {
        items = list
        recluster(mapView, force = true)
    }

    fun recluster(mapView: MapView, force: Boolean = false) {
        val zoom = mapView.zoomLevelDouble
        if (!force && zoom == clusteredZoom) return
        clusteredZoom = zoom
        val l = local ?: return
        val p = mapView.projection
        val pt = Point()
        val list = items.map { (id, o) ->
            p.toPixels(l.geo(o), pt)
            MarkerClustering.Item(id, pt.x.toDouble(), pt.y.toDouble())
        }
        val byId = items.toMap()
        clusters = MarkerClustering.cluster(list, 40.0 * density).map { cl ->
            val pts = cl.ids.mapNotNull { byId[it] }
            cl.ids to Offset(pts.sumOf { it.x } / pts.size, pts.sumOf { it.y } / pts.size)
        }
        mapView.invalidate()
    }

    override fun draw(c: Canvas, p: Projection) {
        val l = local ?: return
        if (!isEnabled || clusters.isEmpty()) return
        val w = icon.width.toFloat()
        val h = icon.height.toFloat()
        val pt = Point()
        for ((ids, o) in clusters) {
            p.toPixels(l.geo(o), pt)
            val x = pt.x.toFloat()
            val y = pt.y.toFloat()
            if (x < -w || y < -h || x > p.width + w || y > p.height + h) continue
            c.drawBitmap(icon, x - w / 2, y - h, null)
            if (ids.size > 1) {
                val bx = x + w * 0.38f
                val by = y - h * 0.92f
                val r = 9f * density
                c.drawCircle(bx, by, r + 1.5f * density, badgeRing)
                c.drawCircle(bx, by, r, badgeBg)
                c.drawText(if (ids.size > 99) "99+" else ids.size.toString(), bx, by + 4f * density, badgeText)
            }
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val l = local ?: return false
        if (!isEnabled) return false
        val p = mapView.projection
        val w = icon.width
        val h = icon.height
        val pt = Point()
        for ((ids, o) in clusters.asReversed()) {
            p.toPixels(l.geo(o), pt)
            val x = pt.x.toFloat()
            val y = pt.y.toFloat()
            if (abs(e.x - x) <= w / 2 + 4 * density && e.y in (y - h - 4 * density)..(y + 4 * density)) {
                if (ids.size == 1) onPhoto?.invoke(ids[0]) else onCluster?.invoke(ids, l.geo(o))
                return true
            }
        }
        return false
    }
}

class LocationOverlay(private val density: Float) : Overlay() {
    var position: GeoPoint? = null
    var accuracyM: Float = 0f
    var heading: Float? = null
    var color: Int = Color.BLUE
    var stale: Boolean = false

    private val point = Point()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE }
    private val cone = Path()

    override fun draw(c: Canvas, projection: Projection) {
        val p = position ?: return
        projection.toPixels(p, point)
        val x = point.x.toFloat()
        val y = point.y.toFloat()
        halo.color = color
        halo.alpha = 28
        if (!stale && accuracyM in 1f..200f) {
            c.drawCircle(x, y, projection.metersToPixels(accuracyM, p.latitude, projection.zoomLevel), halo)
        }
        heading?.let { h ->
            halo.alpha = 70
            val r = 34f * density
            cone.reset()
            cone.moveTo(x, y)
            cone.lineTo(x + r * sin(Math.toRadians(-25.0)).toFloat(), y - r * cos(Math.toRadians(25.0)).toFloat())
            cone.lineTo(x + r * sin(Math.toRadians(25.0)).toFloat(), y - r * cos(Math.toRadians(25.0)).toFloat())
            cone.close()
            c.save()
            c.rotate(h, x, y)
            c.drawPath(cone, halo)
            c.restore()
        }
        fill.color = color
        fill.alpha = if (stale) 110 else 255
        white.alpha = if (stale) 160 else 255
        c.drawCircle(x, y, 8f * density, white)
        c.drawCircle(x, y, 5.5f * density, fill)
    }
}

class OverlayGroup : Overlay() {
    val items = ArrayList<Overlay>()

    fun replace(map: MapView, newItems: List<Overlay>) {
        items.forEach { it.onDetach(map) }
        items.clear()
        items.addAll(newItems)
    }

    override fun draw(c: Canvas, projection: Projection) {
        if (!isEnabled) return
        for (o in items) if (o.isEnabled) o.draw(c, projection)
    }

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (!shadow) draw(c, mapView.projection)
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean =
        isEnabled && items.asReversed().any { it.isEnabled && it.onSingleTapConfirmed(e, mapView) }

    override fun onDetach(mapView: MapView) = items.forEach { it.onDetach(mapView) }
}
