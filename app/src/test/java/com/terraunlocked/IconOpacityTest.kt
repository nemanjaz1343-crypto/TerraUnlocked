package com.terraunlocked
import org.junit.Assert.*
import org.junit.Test

class IconOpacityTest {
    @Test fun opacityRangeAndDefault() {
        val old=MapMarkerPolicy.iconOpacity
        try{
            MapMarkerPolicy.iconOpacity=100
            assertEquals(255,MapMarkerPolicy.passive(0xff112233.toInt()) ushr 24)
            MapMarkerPolicy.iconOpacity=40
            assertEquals(102,MapMarkerPolicy.passive(0xff112233.toInt()) ushr 24)
            MapMarkerPolicy.iconOpacity=0
            assertEquals(10,MapMarkerPolicy.iconOpacity)
        }finally{MapMarkerPolicy.iconOpacity=old}
    }
}
