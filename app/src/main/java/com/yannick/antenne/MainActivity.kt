
package com.yannick.antenne

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.telephony.*
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

class MainActivity : AppCompatActivity() {

    private lateinit var map: MapView
    private lateinit var infoText: TextView
    private var antenne: GeoPoint? = null
    private val client = OkHttpClient()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = packageName
        setContentView(R.layout.activity_main)

        map = findViewById(R.id.map)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.controller.setZoom(15.0)
        infoText = findViewById(R.id.infoText)

        findViewById<Button>(R.id.btnRefresh).setOnClickListener { lireAntenne() }
        findViewById<Button>(R.id.btnMaps).setOnClickListener { ouvrirMaps() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        ActivityCompat.requestPermissions(
            this,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.READ_PHONE_STATE
            ),
            1
        )
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        if (cle().isEmpty()) {
            infoText.text = "Aucune clé. Ouvre Réglages et colle ton Token Access OpenCellID."
        } else {
            lireAntenne()
        }
    }

    override fun onPause() {
        super.onPause()
        map.onPause()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) lireAntenne()
        else infoText.text = "Permissions refusées. Active la localisation et l'état du téléphone."
    }

    private fun cle(): String =
        getSharedPreferences("antenne", MODE_PRIVATE).getString("cle", "") ?: ""

    private fun autorise(): Boolean =
        ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED &&
        ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    private fun positionTelephone(): GeoPoint? {
        if (!autorise()) return null
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        var meilleure: Location? = null
        for (p in lm.getProviders(true)) {
            val l = lm.getLastKnownLocation(p) ?: continue
            if (meilleure == null || l.accuracy < meilleure.accuracy) meilleure = l
        }
        return meilleure?.let { GeoPoint(it.latitude, it.longitude) }
    }

    private fun lireAntenne() {
        if (!autorise()) return
        val tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        val cell = try {
            tm.allCellInfo?.firstOrNull { it.isRegistered }
        } catch (e: SecurityException) { null }

        if (cell == null) {
            infoText.text = "Aucune antenne trouvée. Vérifie le réseau et la localisation."
            return
        }

        var mcc = 0; var mnc = 0; var zone = 0; var cid = 0L
        var dbm = 0; var type = ""
        when (cell) {
            is CellInfoLte -> {
                val id = cell.cellIdentity
                mcc = id.mcc; mnc = id.mnc; zone = id.tac; cid = id.ci.toLong()
                dbm = cell.cellSignalStrength.dbm; type = "4G"
            }
            is CellInfoGsm -> {
                val id = cell.cellIdentity
                mcc = id.mcc; mnc = id.mnc; zone = id.lac; cid = id.cid.toLong()
                dbm = cell.cellSignalStrength.dbm; type = "2G"
            }
            is CellInfoWcdma -> {
                val id = cell.cellIdentity
                mcc = id.mcc; mnc = id.mnc; zone = id.lac; cid = id.cid.toLong()
                dbm = cell.cellSignalStrength.dbm; type = "3G"
            }
            else -> {
                infoText.text = "Type de réseau non géré (5G seule)."
                return
            }
        }

        val base = "Réseau $type\nMCC $mcc  MNC $mnc\nZone $zone\nCellule $cid\nSignal $dbm dBm"
        infoText.text = base + "\n\nRecherche de l'antenne..."
        chercher(mcc, mnc, zone, cid, base)
    }

    private fun chercher(mcc: Int, mnc: Int, zone: Int, cid: Long, base: String) {
        val url = "https://opencellid.org/cell/get?key=${cle()}" +
            "&mcc=$mcc&mnc=$mnc&lac=$zone&cellid=$cid&format=json"

        CoroutineScope(Dispatchers.IO).launch {
            val resultat: GeoPoint? = try {
                client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    val json = JSONObject(r.body?.string() ?: "{}")
                    if (json.has("lat")) GeoPoint(json.getDouble("lat"), json.getDouble("lon")) else null
                }
            } catch (e: Exception) { null }

            withContext(Dispatchers.Main) {
                antenne = resultat
                if (resultat == null) {
                    infoText.text = base + "\n\nAntenne absente de la base OpenCellID, ou erreur réseau."
                } else {
                    infoText.text = base + "\n\nPosition estimée de l'antenne, pas exacte."
                    dessiner(resultat)
                }
            }
        }
    }

    private fun dessiner(ant: GeoPoint) {
        map.overlays.clear()
        val moi = positionTelephone()

        val mAnt = Marker(map)
        mAnt.position = ant
        mAnt.title = "Antenne (estimée)"
        map.overlays.add(mAnt)

        if (moi != null) {
            val mMoi = Marker(map)
            mMoi.position = moi
            mMoi.title = "Moi"
            map.overlays.add(mMoi)

            val ligne = Polyline()
            ligne.setPoints(listOf(moi, ant))
            map.overlays.add(ligne)
        }
        map.controller.setCenter(ant)
        map.invalidate()
    }

    private fun ouvrirMaps() {
        val a = antenne
        if (a == null) {
            infoText.append("\nPas encore de position d'antenne.")
            return
        }
        val uri = Uri.parse("google.navigation:q=${a.latitude},${a.longitude}")
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps")
        try {
            startActivity(intent)
        } catch (e: Exception) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${a.latitude},${a.longitude}")))
        }
    }
}
