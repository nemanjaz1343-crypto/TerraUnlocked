package com.terraunlocked

import android.content.Intent
import android.location.Location
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android framework regression: execute the Activity's receiver on the
 * emulator UI thread. No production mock endpoint or test-only broadcast API. */
@RunWith(AndroidJUnit4::class)
class GpsDisplayInstrumentedTest {
    @Test fun weakStaleAndOutOfOrderFixesCannotMoveTrustedMarker() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        context.getSharedPreferences("terra_first_run_v1",0).edit().putBoolean("seen",true).commit()
        context.getSharedPreferences("terra_updates",0).edit().putLong("last_check",System.currentTimeMillis()).commit()
        val activity=inst.startActivitySync(Intent(context,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            inst.runOnMainSync {
                fun field(name:String)=MainActivity::class.java.getDeclaredField(name).apply{isAccessible=true}
                val receiver=field("trackingReceiver").get(activity) as android.content.BroadcastReceiver
                val fog=field("fogOverlay").get(activity) as DiscoveryFogOverlay
                field("followUser").setBoolean(activity,false)
                field("lastKnownFixTime").setLong(activity,0L)
                fog.currentPosition=null
                val now=System.currentTimeMillis()
                fun inject(lat:Double,lon:Double,accuracy:Float,weak:Boolean,time:Long) {
                    receiver.onReceive(activity,Intent(TrackingService.ACTION_FIX).apply {
                        putExtra("lat",lat);putExtra("lon",lon);putExtra("accuracy",accuracy)
                        putExtra("weak",weak);putExtra("fixTime",time)
                        putExtra("confidence",90);putExtra("source","GNSS")
                    })
                }
                inject(25.07,55.14,10f,false,now)
                assertEquals(25.07,fog.currentPosition!!.latitude,0.000001)
                inject(25.5,55.9,90f,true,now+1)
                inject(24.0,54.0,8f,false,now-30000)
                inject(24.0,54.0,8f,false,now-1000)
                assertEquals(25.07,fog.currentPosition!!.latitude,0.000001)
                assertEquals(10f,fog.positionAccuracy,0f)
                inject(25.071,55.141,12f,false,System.currentTimeMillis())
                assertEquals(25.071,fog.currentPosition!!.latitude,0.000001)
                assertEquals(12f,fog.positionAccuracy,0f)
            }
        } finally { inst.runOnMainSync{activity.finish()} }
    }

    @Test fun androidLocationDistanceRejectsTeleportButAllowsNormalMovement() {
        fun fix(lat:Double,lon:Double)=Location("gps").apply{
            latitude=lat;longitude=lon;accuracy=10f
        }
        val start=fix(25.07,55.14)
        val jump=fix(25.5,55.9)
        val walk=fix(25.07002,55.14)
        assertTrue(GpsDisplayPolicy.impossibleJump(start.distanceTo(jump),.25,10f,10f))
        assertTrue(GpsDisplayPolicy.impossibleJump(start.distanceTo(jump),2.0,10f,10f))
        assertFalse(GpsDisplayPolicy.impossibleJump(start.distanceTo(walk),1.0,10f,10f))
    }
}
