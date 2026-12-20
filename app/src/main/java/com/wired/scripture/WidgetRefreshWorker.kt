package com.wired.scripture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.location.Geocoder
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class WidgetRefreshWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        refreshWeather()
        WiredWidgetUpdater.updateAll(applicationContext)
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }

    private fun refreshWeather() {
        val prefs = applicationContext.getSharedPreferences("wired_weather", Context.MODE_PRIVATE)
        val hasPermission =
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            prefs.edit().putString("label", "CLIMA // FALTA PERMISO DE UBICACIÓN").apply()
            return
        }
        val manager = applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val location = try {
            listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .firstNotNullOfOrNull { provider -> manager.getLastKnownLocation(provider) }
        } catch (_: SecurityException) { null }
        if (location == null) {
            prefs.edit().putString("label", "CLIMA // ESPERANDO LA UBICACIÓN DEL DISPOSITIVO").apply()
            return
        }
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}&current=temperature_2m,weather_code&timezone=auto")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
        }
        try {
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val current = json.getJSONObject("current")
            val temp = current.getDouble("temperature_2m")
            val weatherCode = current.optInt("weather_code", -1)
            val unit = current.optString("temperature_2m", "°C")
            val city = try {
                if (Geocoder.isPresent()) {
                    @Suppress("DEPRECATION")
                    Geocoder(applicationContext, Locale("pt", "BR"))
                        .getFromLocation(location.latitude, location.longitude, 1)
                        ?.firstOrNull()
                        ?.let { address -> address.locality ?: address.subAdminArea ?: address.adminArea }
                } else null
            } catch (_: Exception) { null }
            val place = city?.takeIf { it.isNotBlank() } ?: "LOCALIDAD NO DISPONIBLE"
            val label = String.format(Locale("pt", "BR"), "%.1f°C", temp) + "  " + place.uppercase(Locale("pt", "BR"))
            prefs.edit().putString("label", label).putFloat("temperature", temp.toFloat()).putInt("weather_code", weatherCode).putString("place", place).putLong("updated_at", System.currentTimeMillis()).apply()
        } finally { connection.disconnect() }
    }
}
