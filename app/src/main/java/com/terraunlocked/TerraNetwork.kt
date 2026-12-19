package com.terraunlocked

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.round

/** Gate all application-owned HTTP requests. The tile SDKs have their own
 * network controls. Requests already in progress and Android location services
 * are not guaranteed to stop when the switch changes. */
internal object TerraNetwork {
    @Volatile var offline: Boolean = false

    @Throws(IOException::class)
    fun open(url: URL): HttpURLConnection {
        if (offline) throw IOException("TERRA offline: online data is disabled")
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw IOException("TERRA requires HTTPS for network requests")
        }
        return url.openConnection() as HttpURLConnection
    }

    /** City-level bias; no raw GPS fix is needed for search or weather. */
    fun approximateCoordinate(value: Double): Double = round(value * 100.0) / 100.0
}
