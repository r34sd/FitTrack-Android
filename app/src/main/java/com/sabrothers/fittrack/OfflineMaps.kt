package com.sabrothers.fittrack

import android.content.Context
import android.util.Log
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.math.cos

/** Saves the map around a session's start, so it still shows after losing signal. */
object OfflineMaps {
    const val STYLE = "https://tiles.openfreemap.org/styles/dark"
    private const val RADIUS_M = 6_000.0
    private const val KEEP = 5

    fun saveAround(context: Context, at: GeoPoint) {
        MapLibre.getInstance(context)
        val manager = OfflineManager.getInstance(context)
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val regions = offlineRegions.orEmpty().sortedByDescending { it.id }
                val near = regions.find { r ->
                    val c = r.definition.bounds?.center ?: return@find false
                    metresBetween(GeoPoint(c.latitude, c.longitude), at) < RADIUS_M / 2
                }
                if (near != null) return download(near) // finishes it if it was cut short
                regions.drop(KEEP - 1).forEach { it.delete(ignoreResult) }
                val dLat = RADIUS_M / 111_195
                val dLon = dLat / cos(Math.toRadians(at.lat)).coerceAtLeast(0.1)
                val area = LatLngBounds.Builder()
                    .include(LatLng(at.lat - dLat, at.lon - dLon)).include(LatLng(at.lat + dLat, at.lon + dLon)).build()
                val definition = OfflineTilePyramidRegionDefinition(STYLE, area, 9.0, 14.0, context.resources.displayMetrics.density)
                manager.createOfflineRegion(definition, ByteArray(0), object : OfflineManager.CreateOfflineRegionCallback {
                    override fun onCreate(offlineRegion: OfflineRegion) = download(offlineRegion)
                    override fun onError(error: String) = log(error)
                })
            }
            override fun onError(error: String) = log(error)
        })
    }

    private fun download(region: OfflineRegion) {
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (!status.isComplete) return
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                Log.i("FitTrack", "Offline map ready: ${status.completedResourceCount} files, ${status.completedResourceSize / 1024} KB")
            }
            override fun onError(error: OfflineRegionError) = log(error.message)
            override fun mapboxTileCountLimitExceeded(limit: Long) = log("Offline map is over $limit tiles")
        })
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    private val ignoreResult = object : OfflineRegion.OfflineRegionDeleteCallback {
        override fun onDelete() {}
        override fun onError(error: String) = log(error)
    }

    private fun log(message: String) { Log.w("FitTrack", "Offline map: $message") }
}
