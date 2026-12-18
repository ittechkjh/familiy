package com.family.childapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat

data class SimpleLocation(
    val lat: Double,
    val lng: Double,
    val accuracy: Float,
    val timeMs: Long
)

object LocationHelper {
    fun hasLocationPermission(ctx: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun getBestLastLocation(ctx: Context): SimpleLocation? {
        if (!hasLocationPermission(ctx)) return null
        return try {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            var best: Location? = null
            for (p in providers) {
                val loc = try {
                    if (lm.isProviderEnabled(p)) lm.getLastKnownLocation(p) else null
                } catch (_: Exception) {
                    null
                }
                if (loc != null) {
                    if (best == null || loc.time > best.time) {
                        best = loc
                    }
                }
            }
            best?.let {
                SimpleLocation(
                    lat = it.latitude,
                    lng = it.longitude,
                    accuracy = it.accuracy,
                    timeMs = if (it.time > 0L) it.time else System.currentTimeMillis()
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
