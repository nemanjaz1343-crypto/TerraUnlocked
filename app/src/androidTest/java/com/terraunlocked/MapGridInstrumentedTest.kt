package com.terraunlocked

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MapGridInstrumentedTest {
    @Test fun gridDrawsWithoutInterceptingTouch() {
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync{
            val view=TacticalGridView(inst.targetContext)
            view.layout(0,0,480,720)
            val bitmap=Bitmap.createBitmap(480,720,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            assertTrue(android.graphics.Color.alpha(bitmap.getPixel(60,350))>0)
            assertFalse(view.isClickable)
            assertFalse(view.isFocusable)
            bitmap.recycle()
        }
    }
    @Test fun fallbackDiningAndBundledEventsAreAvailableOffline() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        val marinaDining=DubaiDiningSeed.nearby(25.078,55.145,16.0)
        assertEquals(listOf("dining_sky"),marinaDining.map {it.id})
        assertTrue(marinaDining.all {it.brief.isNotBlank() && it.source.startsWith("https://")})
        val raw=context.assets.open("dubai-events.json").bufferedReader().use{it.readText()}
        val events=PublicEventCatalog.parse(raw)
        val date=java.time.OffsetDateTime.parse("2026-11-28T18:00:00+04:00").toInstant().toEpochMilli()
        assertTrue(events.count{EventPolicy.upcoming(it,date)}>=8)
        assertTrue(PublicEventCatalog.revision(raw)>0)
    }
}
