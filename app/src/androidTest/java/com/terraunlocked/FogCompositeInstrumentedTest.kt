package com.terraunlocked

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FogCompositeInstrumentedTest {
    @Test fun complementaryFogMatchesClipWithoutDoubleBlending() {
        val view=RectF(0f,0f,40f,32f)
        val insideCases=listOf(RectF(3f,5f,14f,22f),RectF(0f,1f,40f,29f),RectF(8f,0f,32f,32f),view)
        val fog=Paint().apply { color=Color.argb(138,4,15,28) }
        val side=40*32
        fun pixels(render:(Canvas)->Unit):IntArray {
            val tile=Bitmap.createBitmap(40,32,Bitmap.Config.ARGB_8888)
            tile.eraseColor(Color.rgb(128,148,171))
            render(Canvas(tile))
            val original=IntArray(side)
            tile.getPixels(original,0,40,0,0,40,32)
            tile.recycle()
            return original
        }
        for(mask in insideCases) {
            val clipped=pixels {
                it.clipOutRect(mask)
                it.drawRect(view,fog)
            }
            val rectangles=pixels {FogComposite.drawOutside(it,view,mask,fog)}
            assertArrayEquals(clipped,rectangles)
        }
    }
}
