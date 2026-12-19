package com.terraunlocked

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class TerraNetworkTest {
    @After fun reset() { TerraNetwork.offline = false }

    @Test fun offlineBlocksBeforeOpeningAnyConnection() {
        var opened = false
        val url = URL(null, "https://example.invalid/", object : URLStreamHandler() {
            override fun openConnection(u: URL): URLConnection {
                opened = true
                throw AssertionError("Offline mode must not open a connection")
            }
        })
        TerraNetwork.offline = true
        try { TerraNetwork.open(url); fail("Expected offline rejection") }
        catch (_: IOException) { }
        assertFalse(opened)
    }

    @Test fun onlineAllowsHttpsWithoutChangingTheUrl() {
        var opened = false
        val url = URL(null, "https://example.invalid/test", object : URLStreamHandler() {
            override fun openConnection(u: URL): URLConnection {
                opened = true
                return object : HttpURLConnection(u) {
                    override fun connect() { }
                    override fun disconnect() { }
                    override fun usingProxy() = false
                }
            }
        })
        TerraNetwork.offline = false
        assertEquals(url, TerraNetwork.open(url).url)
        assertTrue(opened)
    }

    @Test fun cleartextIsRejectedEvenWhenOnline() {
        TerraNetwork.offline = false
        try { TerraNetwork.open(URL("http://example.invalid/")); fail("Expected HTTPS rejection") }
        catch (_: IOException) { }
    }

    @Test fun approximateLocationIsRoundedNotExact() {
        assertEquals(25.08, TerraNetwork.approximateCoordinate(25.076543), 1e-9)
        assertEquals(-55.14, TerraNetwork.approximateCoordinate(-55.138765), 1e-9)
        assertEquals(180.0, TerraNetwork.approximateCoordinate(179.999), 1e-9)
        assertEquals(-90.0, TerraNetwork.approximateCoordinate(-89.999), 1e-9)
    }
}
