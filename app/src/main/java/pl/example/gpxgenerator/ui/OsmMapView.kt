package pl.example.gpxgenerator.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint as OsmGeoPoint
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import pl.example.gpxgenerator.model.GeoPoint

enum class MapSelectionMode { SET_START, SET_END, SET_VIA, VIEW_ONLY }
data class ViaMapPoint(val id: Long, val number: Int, val point: GeoPoint)

@Composable
fun OsmMapView(
    startPoint: GeoPoint?,
    endPoint: GeoPoint?,
    routePoints: List<GeoPoint>?,
    selectionMode: MapSelectionMode,
    onPointSelected: (GeoPoint) -> Unit,
    onStartPointSet: ((GeoPoint) -> Unit)? = null,
    onEndPointSet: ((GeoPoint) -> Unit)? = null,
    focusRequest: GeoPoint? = null,
    onFocusHandled: () -> Unit = {},
    viaPoints: List<ViaMapPoint> = emptyList(),
    selectedViaId: Long? = null,
    onViaPointSet: (Long, GeoPoint) -> Unit = { _, _ -> },
    onMarkerSelected: (MapSelectionMode, Long?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier.fillMaxWidth().height(320.dp).clipToBounds(),
    comparisonTracks: List<List<GeoPoint>> = emptyList()
) {
    val darkTheme = LocalAppDarkTheme.current
    val cameraLat = rememberSaveable { mutableDoubleStateOf(startPoint?.latitude ?: 49.9961) }
    val cameraLon = rememberSaveable { mutableDoubleStateOf(startPoint?.longitude ?: 20.0358) }
    val cameraZoom = rememberSaveable { mutableDoubleStateOf(7.5) }
    val framedRoute = remember { arrayOfNulls<List<GeoPoint>>(1) }
    // Keep the user's zoom while switching between variants of the same comparison.
    val frame = comparisonTracks.firstOrNull() ?: routePoints
    val routeBounds = remember(frame, comparisonTracks) {
        routePoints?.takeIf { it.isNotEmpty() }?.let { points ->
            var south = points.first().latitude
            var north = south
            var west = points.first().longitude
            var east = west
            for (track in comparisonTracks.ifEmpty { listOf(points) }) for (point in track) {
                south = minOf(south, point.latitude)
                north = maxOf(north, point.latitude)
                west = minOf(west, point.longitude)
                east = maxOf(east, point.longitude)
            }
            BoundingBox(north + 0.001, east + 0.001, south - 0.001, west - 0.001)
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            Configuration.getInstance().userAgentValue = context.packageName
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
                controller.setZoom(cameraZoom.doubleValue)
                controller.setCenter(OsmGeoPoint(cameraLat.doubleValue, cameraLon.doubleValue))
                addMapListener(object : MapListener {
                    override fun onScroll(event: ScrollEvent): Boolean {
                        if (width > 0 && height > 0) {
                            val center = mapCenter
                            cameraLat.doubleValue = center.latitude
                            cameraLon.doubleValue = center.longitude
                        }
                        return false
                    }
                    override fun onZoom(event: ZoomEvent): Boolean {
                        cameraZoom.doubleValue = event.zoomLevel
                        return false
                    }
                })
            }
        },
        update = { map ->
            map.overlayManager.tilesOverlay.setColorFilter(if (darkTheme) TilesOverlay.INVERT_COLORS else null)
            map.overlays.clear()
            val editable = selectionMode != MapSelectionMode.VIEW_ONLY
            map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: OsmGeoPoint?): Boolean {
                    if (p == null || !editable) return false
                    onPointSelected(GeoPoint(p.latitude, p.longitude))
                    return true
                }
                override fun longPressHelper(p: OsmGeoPoint?): Boolean = false
            }))
            fun drawTrack(points: List<GeoPoint>, active: Boolean, index: Int) {
                if (points.isEmpty()) return
                map.overlays.add(Polyline(map).apply {
                    outlinePaint.color = variantColor(index, darkTheme)
                    if (!active) outlinePaint.alpha = 145
                    outlinePaint.strokeWidth = if (active) 8f else 5f
                    setPoints(points.map { OsmGeoPoint(it.latitude, it.longitude) })
                })
            }
            comparisonTracks.forEachIndexed { index, track ->
                if (track !== routePoints) drawTrack(track, false, index)
            }
            routePoints?.let { points -> drawTrack(points, true, comparisonTracks.indexOfFirst { it === points }) }
            fun addMarker(point: GeoPoint, label: String, titleText: String, color: Int,
                          mode: MapSelectionMode, id: Long? = null, changed: (GeoPoint) -> Unit) {
                val markerEditable = editable && (id == null || id >= 0)
                val selected = selectionMode == mode && (mode != MapSelectionMode.SET_VIA || selectedViaId == id)
                map.overlays.add(Marker(map).apply {
                    position = OsmGeoPoint(point.latitude, point.longitude)
                    title = titleText
                    icon = RoutePinDrawable(label, color, selected, darkTheme, map.resources.displayMetrics.density)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    isDraggable = markerEditable
                    setOnMarkerClickListener { _, _ ->
                        if (markerEditable) onMarkerSelected(mode, id)
                        true
                    }
                    setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                        override fun onMarkerDrag(marker: Marker?) {}
                        override fun onMarkerDragStart(marker: Marker?) {}
                        override fun onMarkerDragEnd(marker: Marker?) {
                            if (markerEditable) marker?.position?.let {
                                val proposed = GeoPoint(it.latitude, it.longitude)
                                // The model may require confirmation. Keep the existing pin until
                                // it accepts the edit; cancellation must not leave a moved marker.
                                marker.position = OsmGeoPoint(point.latitude, point.longitude)
                                map.invalidate()
                                changed(proposed)
                                onMarkerSelected(mode, id)
                            }
                        }
                    })
                })
            }
            startPoint?.let { addMarker(it, "S", "Start", Color.rgb(21, 128, 61), MapSelectionMode.SET_START) {
                point -> onStartPointSet?.invoke(point) ?: onPointSelected(point)
            } }
            viaPoints.forEach { via ->
                addMarker(via.point, via.number.toString(), "Via ${via.number}", Color.rgb(180, 83, 9),
                    MapSelectionMode.SET_VIA, via.id) { onViaPointSet(via.id, it) }
            }
            endPoint?.let { addMarker(it, "M", "Meta", Color.rgb(185, 28, 28), MapSelectionMode.SET_END) {
                point -> onEndPointSet?.invoke(point) ?: onPointSelected(point)
            } }
            focusRequest?.let {
                map.controller.setZoom(15.0)
                map.controller.setCenter(OsmGeoPoint(it.latitude, it.longitude))
                onFocusHandled()
            }
            if (frame != null && routeBounds != null && framedRoute[0] !== frame) {
                framedRoute[0] = frame
                val padding = (48 * map.resources.displayMetrics.density).toInt()
                map.doOnLayout {
                    if (framedRoute[0] === frame) {
                        map.zoomToBoundingBox(routeBounds, false, padding)
                    }
                }
            }
            if (routePoints == null) framedRoute[0] = null
            map.invalidate()
        }
    )
}

/** Drawn pin with a readable number/letter; no bitmap assets or per-marker downloads. */
private class RoutePinDrawable(private val label: String, private val color: Int,
    private val selected: Boolean, private val darkTheme: Boolean, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun getIntrinsicWidth() = (40 * density).toInt()
    override fun getIntrinsicHeight() = (50 * density).toInt()
    override fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 40f, bounds.height() / 50f)
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawPath(Path().apply { moveTo(10f, 26f); lineTo(20f, 48f); lineTo(30f, 26f); close() }, paint)
        canvas.drawCircle(20f, 20f, 17f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (selected) 4f else 2f
        paint.color = if (selected && !darkTheme) Color.rgb(15, 23, 42) else Color.WHITE
        canvas.drawCircle(20f, 20f, 17f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textSize = 18f
        paint.isFakeBoldText = true
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(label, 20f, 20f - (paint.ascent() + paint.descent()) / 2, paint)
        canvas.restoreToCount(saved)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
