package com.family.childapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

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

    fun hasBackgroundLocationPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        } else {
            hasLocationPermission(ctx)
        }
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

    // 능동적으로 최신 GPS / 네트워크 위치를 새로 측정 (최대 8초 대기 후 실패 시 마지막 캐시 위치 폴백)
    @SuppressLint("MissingPermission")
    fun fetchFreshLocation(ctx: Context): SimpleLocation? {
        if (!hasLocationPermission(ctx)) return null
        val lm = try {
            ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        } catch (_: Exception) {
            return null
        }

        val providers = buildList {
            // 실내에서도 빠르게 잡히는 NETWORK_PROVIDER를 우선 추가
            if (try { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) } catch (_: Exception) { false }) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (try { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) } catch (_: Exception) { false }) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (try { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) } catch (_: Exception) { false }) {
                    add(0, LocationManager.FUSED_PROVIDER)
                }
            }
        }

        if (providers.isEmpty()) {
            return getBestLastLocation(ctx)?.copy(timeMs = System.currentTimeMillis())
        }

        val resultRef = AtomicReference<Location?>(null)
        val latch = CountDownLatch(1)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val signals = mutableListOf<CancellationSignal>()
            val exec = Executors.newCachedThreadPool()
            try {
                for (provider in providers) {
                    val signal = CancellationSignal()
                    signals.add(signal)
                    lm.getCurrentLocation(provider, signal, exec) { loc ->
                        if (loc != null && resultRef.compareAndSet(null, loc)) {
                            latch.countDown()
                        }
                    }
                }
                latch.await(8, TimeUnit.SECONDS)
            } catch (_: Exception) {
            } finally {
                signals.forEach { try { it.cancel() } catch (_: Exception) {} }
                exec.shutdownNow()
            }
        } else {
            val listeners = mutableListOf<LocationListener>()
            try {
                for (provider in providers) {
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            if (resultRef.compareAndSet(null, location)) {
                                latch.countDown()
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                        override fun onProviderEnabled(provider: String) {}
                        override fun onProviderDisabled(provider: String) {}
                    }
                    listeners.add(listener)
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                }
                latch.await(8, TimeUnit.SECONDS)
            } catch (_: Exception) {
            } finally {
                listeners.forEach { try { lm.removeUpdates(it) } catch (_: Exception) {} }
            }
        }

        val fresh = resultRef.get()
        if (fresh != null) {
            return SimpleLocation(
                lat = fresh.latitude,
                lng = fresh.longitude,
                accuracy = fresh.accuracy,
                timeMs = System.currentTimeMillis()
            )
        }
        return getBestLastLocation(ctx)?.copy(timeMs = System.currentTimeMillis())
    }
}
