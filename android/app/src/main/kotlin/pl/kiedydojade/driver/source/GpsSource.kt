package pl.kiedydojade.driver.source

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import pl.kiedydojade.driver.core.Fix

/** The phone's own GPS receiver, one reading a second. No Google Play services needed. */
class GpsSource(private val context: Context) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listener: LocationListener? = null

    fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun enabled(): Boolean = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)

    /** Readings arrive on the main thread until [stop]. Does nothing without the permission. */
    fun start(onFix: (Fix) -> Unit) {
        if (!allowed() || listener != null || LocationManager.GPS_PROVIDER !in manager.allProviders) return
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) = onFix(location.toFix())
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Android 9 and older still call it, and crash if it is missing")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper())
            listener = l
        } catch (_: SecurityException) {
            // the permission was taken back in the meantime; the screen asks again
        }
    }

    fun stop() {
        listener?.let(manager::removeUpdates)
        listener = null
    }

    private fun Location.toFix() = Fix(
        latitude, longitude, time / 1000, if (hasSpeed()) speed.toDouble() else null,
        if (hasAccuracy()) accuracy.toDouble() else 20.0,
    )
}
