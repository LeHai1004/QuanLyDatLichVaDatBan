package com.ute.quanlydatban.util

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.ute.quanlydatban.R
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

object LocationUtil {
    const val ERROR_PERMISSION_REQUIRED = "LOCATION_PERMISSION_REQUIRED"
    const val ERROR_LOCATION_DISABLED = "LOCATION_DISABLED"
    const val ERROR_LOCATION_UNAVAILABLE = "LOCATION_UNAVAILABLE"

    @Volatile
    var currentLocation: Location? = null
        private set

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun isValidCoordinates(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() && longitude.isFinite() && latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            (latitude != 0.0 || longitude != 0.0)

    fun distanceText(context: Context, latitude: Double, longitude: Double): String? {
        if (!hasPermission(context) || !isLocationEnabled(context)) return null
        val origin = currentLocation ?: return null
        if (!isValidCoordinates(latitude, longitude)) return null

        val distance = FloatArray(1)
        Location.distanceBetween(origin.latitude, origin.longitude, latitude, longitude, distance)
        val format = DecimalFormat("0.0", DecimalFormatSymbols.getInstance(Locale.getDefault()))
        return if (distance[0] < METERS_PER_KILOMETER) {
            context.getString(R.string.location_distance_meters, format.format(distance[0]))
        } else {
            context.getString(R.string.location_distance_kilometers, format.format(distance[0] / METERS_PER_KILOMETER))
        }
    }

    fun requestCurrentLocation(context: Context, onResult: (Result<Location>) -> Unit) {
        currentLocation = null
        if (!hasPermission(context)) {
            onResult(Result.failure(IllegalStateException(ERROR_PERMISSION_REQUIRED)))
            return
        }

        val manager = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            onResult(Result.failure(IllegalStateException(ERROR_LOCATION_UNAVAILABLE)))
            return
        }

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (providers.isEmpty()) {
            onResult(Result.failure(IllegalStateException(ERROR_LOCATION_DISABLED)))
            return
        }

        val handler = Handler(Looper.getMainLooper())
        var completed = false
        lateinit var listener: LocationListener
        fun finish(result: Result<Location>) {
            if (completed) return
            completed = true
            handler.removeCallbacksAndMessages(null)
            runCatching { manager.removeUpdates(listener) }
            result.onSuccess { currentLocation = it }
            onResult(result)
        }

        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                finish(Result.success(location))
            }

            @Deprecated("Deprecated by Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        val recentLocation = providers.mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }.filter { System.currentTimeMillis() - it.time <= MAX_CACHED_LOCATION_AGE_MS }
            .maxByOrNull { it.time }

        var requested = false
        providers.forEach { provider ->
            runCatching {
                @Suppress("DEPRECATION")
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                requested = true
            }
        }
        if (!requested) {
            if (recentLocation != null) finish(Result.success(recentLocation))
            else finish(Result.failure(IllegalStateException(ERROR_LOCATION_UNAVAILABLE)))
            return
        }
        handler.postDelayed({
            if (recentLocation != null) finish(Result.success(recentLocation))
            else finish(Result.failure(IllegalStateException(ERROR_LOCATION_UNAVAILABLE)))
        }, LOCATION_TIMEOUT_MS)
    }

    private fun isLocationEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).any { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
    }

    fun openDirections(context: Context, latitude: Double, longitude: Double): Boolean {
        if (!isValidCoordinates(latitude, longitude)) return false
        val coordinates = "$latitude,$longitude"
        val mapsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$coordinates"))
            .setPackage(GOOGLE_MAPS_PACKAGE)
        return try {
            context.startActivity(mapsIntent)
            true
        } catch (_: ActivityNotFoundException) {
            openWebDirections(context, coordinates)
        } catch (_: SecurityException) {
            openWebDirections(context, coordinates)
        }
    }

    private fun openWebDirections(context: Context, coordinates: String): Boolean = try {
        val url = "https://www.google.com/maps/dir/?api=1&destination=$coordinates"
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (_: Exception) {
        false
    }

    private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
    private const val METERS_PER_KILOMETER = 1000f
    private const val MAX_CACHED_LOCATION_AGE_MS = 30_000L
    private const val LOCATION_TIMEOUT_MS = 12_000L
}
