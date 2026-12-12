package com.terraunlocked

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BackgroundTrackingInstrumentedTest {
    @Test fun trackingSurvivesTaskRemovalAndScreenOff() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        val prefs=context.getSharedPreferences("terra_tracking_state",Context.MODE_PRIVATE)
        val power=context.getSystemService(Context.POWER_SERVICE) as PowerManager
        fun shell(command:String):String =
            ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(command))
                .bufferedReader().use{it.readText()}
        fun await(message:String,timeout:Long=12000L,condition:()->Boolean) {
            val deadline=SystemClock.elapsedRealtime()+timeout
            while(!condition() && SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(200)
            assertTrue(message,condition())
        }
        val raw=File(context.filesDir,"terra_gps_raw.csv")
        val activity=inst.startActivitySync(Intent(context,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            inst.runOnMainSync {
                activity.startForegroundService(Intent(activity,TrackingService::class.java)
                    .setAction(TrackingService.ACTION_START))
            }
            await("TRACK must start"){TrackingService.running && prefs.getBoolean("requested",false)}
            await("Recording CPU wake lock must be held"){
                shell("dumpsys power").lineSequence().any{it.contains("PARTIAL_WAKE_LOCK") && it.contains("TerraUnlocked:ActiveTrack")}
            }
            inst.runOnMainSync{activity.finishAndRemoveTask()}
            shell("input keyevent 223")
            await("Screen must be asleep"){!power.isInteractive}
            val started=System.currentTimeMillis()
            SystemClock.sleep(20000)
            assertFalse("Display must remain off",power.isInteractive)
            assertTrue("Service must survive task dismissal and sleep",TrackingService.running)
            assertTrue(prefs.getBoolean("requested",false))
            assertFalse("Explicit TRACK cannot enter low-power REST",TrackingService.resting)
            assertTrue("CPU lock must still be held",
                shell("dumpsys power").lineSequence().any{it.contains("PARTIAL_WAKE_LOCK") && it.contains("TerraUnlocked:ActiveTrack")})
            // Host injects emulator GNSS during this test. Log whether a real
            // provider callback reached the raw history while the screen was off.
            val received=runCatching {raw.useLines {lines->
                lines.drop(1).any{(it.substringBefore(',').toLongOrNull()?:0L)>=started}
            }}.getOrDefault(false)
            println("TERRA_SCREEN_OFF_LOCATION_CALLBACK="+received)
        } finally {
            shell("input keyevent 224")
            shell("wm dismiss-keyguard")
            context.startService(Intent(context,TrackingService::class.java)
                .setAction(TrackingService.ACTION_STOP))
            await("STOP must clear requested tracking"){!TrackingService.running && !prefs.getBoolean("requested",false)}
            await("STOP must release recording CPU lock"){
                shell("dumpsys power").lineSequence().none{it.contains("PARTIAL_WAKE_LOCK") && it.contains("TerraUnlocked:ActiveTrack")}
            }
        }
    }
}
