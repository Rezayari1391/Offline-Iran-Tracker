package com.example.iranofflinegps

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.json.JSONObject
import java.io.File

class MainActivity : Activity(), LocationListener {
    private lateinit var mapView: MapView
    private lateinit var info: TextView
    private lateinit var status: TextView
    private lateinit var locationManager: LocationManager
    private var map: MapLibreMap? = null
    private var marker: Marker? = null
    private var tileServer: MbtilesServer? = null
    private var lastLocation: Location? = null

    private val mapFile: File by lazy { File(filesDir, "iran-shortbread.mbtiles") }
    private val importRequest = 4102
    private val locationRequest = 4103

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(applicationContext)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101820.toInt())
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
        }
        val importButton = Button(this).apply {
            text = "انتخاب نقشه ایران"
            setOnClickListener { chooseMapFile() }
        }
        val gpsButton = Button(this).apply {
            text = "شروع GPS"
            setOnClickListener { startGps() }
        }
        toolbar.addView(importButton, LinearLayout.LayoutParams(0, -2, 1f))
        toolbar.addView(gpsButton, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(toolbar)

        mapView = MapView(this)
        root.addView(mapView, LinearLayout.LayoutParams(-1, 0, 1f))

        status = TextView(this).apply {
            text = "ابتدا فایل نقشه MBTiles ایران را انتخاب کنید."
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            setPadding(12, 8, 12, 4)
        }
        info = TextView(this).apply {
            text = "GPS: خاموش"
            setTextColor(0xFFB8D7F0.toInt())
            textSize = 13f
            setPadding(12, 4, 12, 12)
        }
        root.addView(status)
        root.addView(info)
        setContentView(root)

        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { readyMap ->
            map = readyMap
            if (mapFile.exists()) loadOfflineStyle() else showNoMapMessage()
        }
    }

    private fun chooseMapFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, importRequest)
    }

    @Deprecated("Deprecated by Android; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == importRequest && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            status.text = "در حال کپی نقشه به حافظه برنامه..."
            try {
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "فایل انتخاب‌شده قابل خواندن نیست" }
                    mapFile.outputStream().use { output -> input.copyTo(output) }
                }
                loadOfflineStyle()
            } catch (e: Exception) {
                status.text = "خطا در وارد کردن نقشه: ${e.message}"
            }
        }
    }

    private fun loadOfflineStyle() {
        try {
            tileServer?.stop()
            tileServer = MbtilesServer(mapFile).also { it.start(SOCKET_READ_TIMEOUT, false) }
            val style = JSONObject().apply {
                put("version", 8)
                put("name", "Iran Offline Shortbread")
                put("sources", JSONObject().put("iran", JSONObject()
                    .put("type", "vector")
                    .put("tiles", org.json.JSONArray().put("http://127.0.0.1:8765/{z}/{x}/{y}.pbf"))
                    .put("minzoom", 0).put("maxzoom", 14)))
                put("layers", org.json.JSONArray().apply {
                    put(JSONObject().put("id", "background").put("type", "background")
                        .put("paint", JSONObject().put("background-color", "#F2EFE9")))
                    put(fillLayer("ocean", "#AAD3DF"))
                    put(fillLayer("water_polygons", "#AAD3DF"))
                    put(fillLayer("buildings", "#D9D0C9"))
                    put(JSONObject().put("id", "boundaries").put("type", "line").put("source", "iran")
                        .put("source-layer", "boundaries")
                        .put("paint", JSONObject().put("line-color", "#9B7798").put("line-width", 1.0)))
                    put(JSONObject().put("id", "streets").put("type", "line").put("source", "iran")
                        .put("source-layer", "streets")
                        .put("paint", JSONObject().put("line-color", "#C8BFAF").put("line-width", 1.2)))
                })
            }.toString()
            map?.setStyle(Style.Builder().fromJson(style)) {
                status.text = "نقشه آفلاین بارگذاری شد. اینترنت لازم نیست."
                val center = LatLng(32.0, 53.0)
                map?.moveCamera(CameraUpdateFactory.newLatLngZoom(center, 4.5))
                lastLocation?.let { updateMarker(it) }
            }
        } catch (e: Exception) {
            status.text = "نقشه بارگذاری نشد: ${e.message}"
        }
    }

    private fun fillLayer(id: String, color: String): JSONObject = JSONObject()
        .put("id", id).put("type", "fill").put("source", "iran")
        .put("source-layer", id)
        .put("paint", JSONObject().put("fill-color", color).put("fill-opacity", 0.8))

    private fun showNoMapMessage() {
        status.text = "برای شروع، فایل iran-shortbread-1.0.mbtiles را وارد کنید."
        map?.setStyle(Style.Builder().fromJson("""{"version":8,"sources":{},"layers":[{"id":"bg","type":"background","paint":{"background-color":"#e8e4dc"}}]}"""))
    }

    private fun startGps() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), locationRequest)
            return
        }
        try {
            if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                status.text = "GPS دستگاه خاموش است؛ آن را روشن کنید."
                return
            }
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this)
            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { onLocationChanged(it) }
            status.text = "در انتظار دریافت موقعیت ماهواره‌ای..."
        } catch (e: Exception) {
            status.text = "خطای GPS: ${e.message}"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == locationRequest && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startGps()
        else if (requestCode == locationRequest) status.text = "اجازه موقعیت مکانی داده نشد."
    }

    override fun onLocationChanged(location: Location) {
        lastLocation = location
        updateMarker(location)
        info.text = "عرض: ${location.latitude}\nطول: ${location.longitude}\nدقت: ${location.accuracy.toInt()} متر"
        status.text = "GPS فعال است؛ موقعیت در حال به‌روزرسانی است."
    }

    private fun updateMarker(location: Location) {
        val point = LatLng(location.latitude, location.longitude)
        val currentMap = map ?: return
        if (marker == null) {
            marker = currentMap.addMarker(MarkerOptions().position(point).title("موقعیت فعلی من"))
        } else {
            marker?.position = point
        }
        currentMap.animateCamera(CameraUpdateFactory.newLatLng(point))
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) status.text = "GPS خاموش شد."
    }
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() { mapView.onPause(); super.onPause() }
    override fun onStop() { mapView.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() {
        try { locationManager.removeUpdates(this) } catch (_: Exception) {}
        tileServer?.stop()
        mapView.onDestroy()
        super.onDestroy()
    }
}
