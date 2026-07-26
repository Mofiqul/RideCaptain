package com.example.zippydriver.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import com.example.zippydriver.data.model.Position
import com.example.zippydriver.data.model.RideStatus
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

@Composable
fun DriverMap(
    position: Position?,
    isTracking: Boolean,
    shouldCenter: Boolean = false,
    onCentered: () -> Unit = {},
    pickupLocation: Position? = null,
    destinationLocation: Position? = null,
    rideStatus: RideStatus? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        Configuration.getInstance().userAgentValue = context.packageName
    }

    var mapView by remember { mutableStateOf<MapView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            mapView?.onDetach()
        }
    }

    val driverIcon = remember(context) { createCustomMarker(context, "#2196F3", isDriver = true) }
    val pickupIcon = remember(context) { createCustomMarker(context, "#4CAF50", isDriver = false) }
    val destIcon = remember(context) { createCustomMarker(context, "#F44336", isDriver = false) }

    AndroidView(
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                controller.setZoom(17.0)
                
                val defaultPoint = GeoPoint(26.1445, 91.7362)
                controller.setCenter(defaultPoint)
                
                mapView = this
            }
        },
        modifier = modifier,
        update = { map ->
            map.overlays.clear()
            
            val driverPoint = position?.let { GeoPoint(it.latitude, it.longitude) }
            val pickupPoint = pickupLocation?.let { GeoPoint(it.latitude, it.longitude) }
            val destPoint = destinationLocation?.let { GeoPoint(it.latitude, it.longitude) }

            // Add driver marker
            driverPoint?.let { dp ->
                val driverMarker = Marker(map).apply {
                    this.position = dp
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = driverIcon
                    title = "Your Location"
                }
                map.overlays.add(driverMarker)
            }

            // Add pickup marker
            pickupPoint?.let { pp ->
                val pickupMarker = Marker(map).apply {
                    this.position = pp
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = pickupIcon
                    title = "Pickup Location"
                }
                map.overlays.add(pickupMarker)
            }

            // Add destination marker
            destPoint?.let { dp ->
                val destMarker = Marker(map).apply {
                    this.position = dp
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = destIcon
                    title = "Destination"
                }
                map.overlays.add(destMarker)
            }

            // Polyline logic
            when (rideStatus) {
                RideStatus.PENDING, RideStatus.REQUESTED, RideStatus.ACCEPTED, RideStatus.ARRIVED -> {
                    if (driverPoint != null && pickupPoint != null) {
                        val polyline = Polyline().apply {
                            setPoints(listOf(driverPoint, pickupPoint))
                            outlinePaint.color = "#2196F3".toColorInt()
                            outlinePaint.strokeWidth = 12f
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                        }
                        map.overlays.add(polyline)
                        if (isTracking || shouldCenter) map.controller.animateTo(driverPoint)
                    }
                }
                RideStatus.ONPROGRESS -> {
                    if (driverPoint != null && destPoint != null) {
                        val polyline = Polyline().apply {
                            setPoints(listOf(driverPoint, destPoint))
                            outlinePaint.color = "#4CAF50".toColorInt()
                            outlinePaint.strokeWidth = 12f
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                        }
                        map.overlays.add(polyline)
                        if (isTracking || shouldCenter) map.controller.animateTo(driverPoint)
                    }
                }
                else -> {
                    if ((isTracking || shouldCenter) && driverPoint != null) {
                        map.controller.animateTo(driverPoint)
                    }
                }
            }
            
            if (shouldCenter) {
                onCentered()
            }
            
            map.invalidate()
        }
    )
}

private fun createCustomMarker(context: Context, colorHex: String, isDriver: Boolean): Drawable {
    val density = context.resources.displayMetrics.density
    val size = (if (isDriver) 32 else 48) * density
    val bitmap = Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val color = colorHex.toColorInt()

    if (isDriver) {
        // Driver icon: Simple navigation arrow (no circle background)
        paint.color = color
        val path = Path()
        // Define arrow points
        val centerX = size / 2
        val centerY = size / 2
        val arrowSize = 12 * density
        
        path.moveTo(centerX, centerY - arrowSize) // Top tip
        path.lineTo(centerX + arrowSize * 0.8f, centerY + arrowSize) // Bottom right
        path.lineTo(centerX, centerY + arrowSize * 0.6f) // Bottom center notch
        path.lineTo(centerX - arrowSize * 0.8f, centerY + arrowSize) // Bottom left
        path.close()
        
        // Add shadow for visibility
        paint.setShadowLayer(4f, 0f, 2f, 0x80000000.toInt())
        canvas.drawPath(path, paint)
        paint.clearShadowLayer()
        
        // Add a thin white outline to make it pop
        paint.style = Paint.Style.STROKE
        paint.color = android.graphics.Color.WHITE
        paint.strokeWidth = 1.5f * density
        canvas.drawPath(path, paint)
    } else {
        // Location Pin (Classic material style)
        paint.color = color
        val path = Path()
        val centerX = size / 2
        val radius = size / 3
        
        // Draw pin head
        path.addCircle(centerX, size / 3, radius, Path.Direction.CW)
        
        // Draw pin needle/tail
        val tailPath = Path()
        tailPath.moveTo(centerX - radius * 0.9f, size / 3 + radius * 0.4f)
        tailPath.lineTo(centerX, size * 0.9f)
        tailPath.lineTo(centerX + radius * 0.9f, size / 3 + radius * 0.4f)
        canvas.drawPath(tailPath, paint)
        canvas.drawPath(path, paint)
        
        // Inner hole
        paint.style = Paint.Style.FILL
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(centerX, size / 3, radius / 2.5f, paint)
    }

    return BitmapDrawable(context.resources, bitmap)
}
