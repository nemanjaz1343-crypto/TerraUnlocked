package com.terraunlocked

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HologramCardInstrumentedTest {
    @Test fun longNameCardUsesExistingSelectionAndCollapsesToTheSameLocation() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val app=inst.targetContext
        app.getSharedPreferences("terra_first_run_v1",0).edit().putBoolean("seen",true).commit()
        app.getSharedPreferences("terra_updates",0).edit().putLong("last_check",System.currentTimeMillis()).commit()
        val activity=inst.startActivitySync(Intent(app,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val objective=ReconObjective("saved_hologram_test","Jumeirah Beach Residence Waterfront Observation Deck",
            "SAVED",25.0787,55.1343,"Map search target","")
        try {
            inst.runOnMainSync {
                val type=MainActivity::class.java
                fun field(name:String)=type.getDeclaredField(name).apply{isAccessible=true}
                type.getDeclaredMethod("showObjective",ReconObjective::class.java).apply{isAccessible=true}
                    .invoke(activity,objective)
                val compact=field("hologramCard").get(activity) as View
                descendants(compact).filterIsInstance<Button>().single{it.text=="›"}.performClick()
                val card=field("hologramCard").get(activity) as View
                val views=descendants(card).toList()
                val title=views.filterIsInstance<TextView>().single{it.text==objective.name}
                assertEquals(2,title.maxLines)
                card.measure(View.MeasureSpec.makeMeasureSpec(350,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
                card.layout(0,0,350,card.measuredHeight)
                assertEquals(2,title.lineCount)
                val buttons=views.filterIsInstance<Button>()
                assertFalse(buttons.any{it.text=="PHOTO CHECK-IN"})
                assertTrue(buttons.any{it.text=="⋯"})
                val active=buttons.single{it.text=="FOLLOW PLACE"}
                active.performClick()
                val store=field("objectiveStore").get(activity) as ObjectiveStore
                assertEquals(objective.id,store.active)
                val activeCard=field("hologramCard").get(activity) as View
                val activeButtons=descendants(activeCard).filterIsInstance<Button>().toList()
                assertTrue(activeButtons.any{it.text=="PHOTO CHECK-IN"})
                assertFalse(activeButtons.any{it.text=="FOLLOW PLACE"})
                activeButtons.single{it.text=="×"}.performClick()
                store.active=null
                val collapsed=field("hologramCard").get(activity) as View
                assertEquals(objective,field("hologramSelection").get(activity))
                descendants(collapsed).filterIsInstance<Button>().single{it.text=="×"}.performClick()
                assertNull(field("hologramCard").get(activity))
                assertNull(field("hologramSelection").get(activity))
            }
        } finally {
            inst.runOnMainSync{activity.finish()}
        }
    }

    @Test fun searchCentersAndSelectsTheKnownBuildingAndPark() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val app=inst.targetContext
        app.getSharedPreferences("terra_first_run_v1",0).edit().putBoolean("seen",true).commit()
        app.getSharedPreferences("terra_updates",0).edit().putLong("last_check",System.currentTimeMillis()).commit()
        val activity=inst.startActivitySync(Intent(app,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            val type=MainActivity::class.java
            fun field(name:String)=type.getDeclaredField(name).apply {isAccessible=true}
            val resolve=type.getDeclaredMethod("resolveAddress",String::class.java).apply {isAccessible=true}
            val dismiss=type.getDeclaredMethod("dismissMapSelection").apply {isAccessible=true}
            val map=field("map").get(activity) as FreeRotationMapView
            inst.runOnMainSync {map.setMapOrientation(31f,false)}
            for((query,id) in listOf("Almas Tower" to "almas","JLT Park" to "jltpark")) {
                // A known place is selected at once; the camera then flies there.
                inst.runOnMainSync {
                    resolve.invoke(activity,query)
                    assertEquals(id,(field("hologramSelection").get(activity) as ReconObjective).id)
                }
                android.os.SystemClock.sleep(2_600)
                inst.runOnMainSync {
                    val selected=field("hologramSelection").get(activity) as ReconObjective
                    assertEquals(selected.latitude,map.mapCenter.latitude,.0001)
                    assertEquals(selected.longitude,map.mapCenter.longitude,.0001)
                    assertEquals(31f,map.mapOrientation,.01f)
                    assertNotNull(field("hologramCard").get(activity))
                    assertEquals(true,dismiss.invoke(activity))
                    assertNull(field("hologramSelection").get(activity))
                    assertNull(field("hologramCard").get(activity))
                }
                android.os.SystemClock.sleep(2_600)
            }
        } finally {
            inst.runOnMainSync {activity.finish()}
        }
    }

    @Test fun projectedMenuFitsANarrowViewportWithAllActions() {
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val context=inst.targetContext
            val density=context.resources.displayMetrics.density
            val w=(280*density).toInt()
            val h=(300*density).toInt()
            val menu=RadialMenuView(context,android.graphics.PointF(4f,h-4f),{}, {})
            menu.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            menu.layout(0,0,w,h)
            val panel=menu.getChildAt(0)
            assertTrue(panel.left>=0 && panel.right<=w)
            assertTrue(panel.top>=0 && panel.bottom<=h)
            val buttons=descendants(panel).filterIsInstance<Button>().toList()
            assertEquals(listOf("Leave a mark","Photo","Search","Mark as visited","Measure Distance","Add objective"),
                buttons.map {it.text.toString()})
            assertTrue(buttons.all {it.measuredHeight>=44*density})
        }
    }

    @Test fun floatingCardRemainsInsideViewportWhenItsPinIsAtTheEdge() {
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.runOnMainSync {
            val context=inst.targetContext
            val camera=HologramCamera(900,1400,48.0,10.0,25.069,55.1411,64e6)
            val layer=BuildingHologramView(context){camera}
            layer.layout(0,0,900,1400)
            val card=View(context)
            card.layout(0,0,540,320)
            layer.attachCard(card)
            val nearEdge=ReconObjective("pin","Jumeirah Beach Residence","SAVED",25.069,55.143,
                "Map search target","")
            layer.update(BuildingHologram(nearEdge,null))
            val bitmap=Bitmap.createBitmap(900,1400,Bitmap.Config.ARGB_8888)
            layer.draw(Canvas(bitmap))
            assertEquals(View.VISIBLE,card.visibility)
            assertTrue(card.translationX>=0f && card.translationX+card.width<=900f)
            assertTrue(card.translationY>=0f && card.translationY+card.height<=1400f)
            bitmap.recycle()
        }
    }

    private fun descendants(view:View):Sequence<View> = sequence {
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
}
