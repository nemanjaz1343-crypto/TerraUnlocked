package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class DataSafetyTest {
    private fun lines(points:List<DiscoveryPoint>)=StringBuilder().also{out->
        points.forEach{DiscoveryCodec.encode(it,out)}
    }.toString()

    private fun read(text:String):Pair<List<DiscoveryPoint>,DiscoveryCodec.Result> {
        val points=ArrayList<DiscoveryPoint>()
        return points to DiscoveryCodec.read(text.byteInputStream(),points)
    }

    private val first=DiscoveryPoint(25.07486672123,-55.1460069,false,1_799_000_000_000L,8.5f,Float.NaN,95)
    private val second=DiscoveryPoint(1.0E-7,0.1+0.2,true,5L)

    @Test fun lineCodecRoundTripsExactly() {
        val text=lines(listOf(first,second))
        assertEquals(2,text.count{it=='\n'})
        assertTrue(text.lines()[1].contains(",5,,,0"))
        val (points,result)=read(text)
        assertEquals(listOf(first,second),points)
        assertEquals(text.length.toLong(),result.validBytes)
        assertFalse(result.damaged)
    }

    @Test fun fastNumberParsingIsBitExact() {
        val random=java.util.Random(7)
        val points=(0 until 200_000).map {
            val lat=(random.nextDouble()-.5)*180
            val lon=(random.nextDouble()-.5)*360
            // Full precision, provider-style seven decimals, and very small values.
            when(it%3) {
                0->DiscoveryPoint(lat,lon,false,it.toLong(),random.nextFloat()*50,random.nextFloat()*9,it%101)
                1->DiscoveryPoint(Math.round(lat*1e7)/1e7,Math.round(lon*1e7)/1e7,true,it.toLong())
                else->DiscoveryPoint(lat*1e-9,-0.0,false,-it.toLong(),3f)
            }
        }
        val (read,result)=read(lines(points))
        assertFalse(result.damaged)
        assertEquals(points,read)
        for(bad in listOf("1.2.3","--1","","-",".","1e","NaN","Infinity","+"))
            assertNull(bad,DiscoveryCodec.decode("$bad,55.0,0,1,,,0"))
        assertNull(DiscoveryCodec.decode("25.0,55.0,0,1,x,,0"))
        assertNull(DiscoveryCodec.decode("25.0,55.0,0,1,,,0,"))
    }

    @Test fun tornTailIsDiscarded() {
        val whole=lines(listOf(first))
        // A truncated last field still has seven fields; only the newline proves it complete.
        val torn=lines(listOf(second)).dropLast(1)
        val (points,result)=read(whole+torn)
        assertEquals(listOf(first),points)
        assertEquals(whole.length.toLong(),result.validBytes)
        assertFalse(result.damaged)
    }

    @Test fun invalidAndOverlongLinesCostOnlyThemselves() {
        val (points,result)=read(lines(listOf(first))+"garbage\n1,2,3\n"+"9".repeat(400)+"\n"+
            lines(listOf(second)))
        assertEquals(listOf(first,second),points)
        assertTrue(result.damaged)
    }

    private fun names(raw:String)=JsonSalvage.read(raw).objects.map{it.getString("n")}

    @Test fun validArraysAreNotDamaged() {
        val result=JsonSalvage.read("""[{"n":"a"},{"n":"b"}]""")
        assertEquals(2,result.objects.size)
        assertFalse(result.damaged)
        assertFalse(JsonSalvage.read("[]").damaged)
        assertTrue(JsonSalvage.read("""[{"n":"a"},5]""").damaged)
    }

    @Test fun salvageKeepsEveryOtherRecord() {
        assertEquals(listOf("a","b"),names("""[{"n":"a"},{"n":"b"},{"n":"c"""))
        assertEquals(listOf("a","c"),names("""[{"n":"a"},{"n":"b,"x":},{"n":"c"}]"""))
        assertEquals(listOf("a","c"),names("""[{"n":"a"},{"n":"b"  ,{"n":"c"}]"""))
        assertEquals(listOf("}{\"","c"),names("""[{"n":"}{\""},{"n" 5 5},{"n":"c"}"""))
        assertTrue(JsonSalvage.read("""[{"n":"a"}""").damaged)
        assertTrue(JsonSalvage.read("not json").damaged)
        val (items,damaged)=JsonSalvage.decode("""[{"n":"a"},{"other":1}]""") {it.getString("n")}
        assertEquals(listOf("a"),items)
        assertTrue(damaged)
    }

    private fun note(time:Long,visits:List<Long> = emptyList(),title:String="n$time")=
        FieldNote(1.0,2.0,title,"POI","body",time,visits=visits)

    @Test fun staleSaveKeepsVisitsAndDeletedNotesStayDeleted() {
        val disk=listOf(note(1,listOf(10,20)),note(2,listOf(30)))
        val merged=VisitPolicy.merge(listOf(note(1,listOf(10),"renamed")),disk)
        assertEquals(listOf(note(1,listOf(10,20),"renamed")),merged)
    }

    @Test fun visitsAreNotMergedAcrossAmbiguousTimes() {
        val items=listOf(note(1),note(1,title="twin"))
        assertEquals(items,VisitPolicy.merge(items,listOf(note(1,listOf(10)))))
    }

    @Test fun limitsAcceptLargeLegacyBackupsAndBoundUnknownEntries() {
        assertTrue(BackupLimits.maxBytes("discoveries.json")>15_000_000L)
        assertTrue(BackupLimits.maxBytes("media/a.jpg")>256L*1024*1024)
        assertEquals(64L*1024*1024,BackupLimits.maxBytes("global_objectives.json"))
        assertEquals(40_000_000L,BackupLimits.maxBytes("unexpected"))
        assertTrue(BackupLimits.MAX_ENTRIES>=100_000)
        assertTrue(BackupLimits.safeMediaName("mission_almas_1.jpg"))
        for(name in listOf("","a/b","..","a\\b","terra_restore_recovery.zip"))
            assertFalse(name,BackupLimits.safeMediaName(name))
        assertTrue(BackupLimits.hasSpace(BackupLimits.MIN_FREE_BYTES+10,10))
        assertFalse(BackupLimits.hasSpace(BackupLimits.MIN_FREE_BYTES+10,11))
    }

    @Test fun onlyUnprotectedPinsAreEvicted() {
        val ids=listOf("done","a","b","active","c")
        assertEquals(listOf("a"),PinEvictionPolicy.evict(ids,setOf("done","active"),2))
        assertTrue(PinEvictionPolicy.evict(ids,ids.toSet(),2).isEmpty())
        assertEquals(listOf("done","a","b"),PinEvictionPolicy.evict(ids,emptySet(),2))
        val many=(1..400).map{"$it"}
        assertTrue(PinEvictionPolicy.evict(many,many.take(300).toSet()).isEmpty())
    }

    @Test fun evictedPlaceIsRebuiltOnlyFromItsOwnPhotoNote() {
        val id="osm_node_42"
        val note=FieldNote(25.0,55.0,"Old fort","CHECKPOINT","History",7,
            attachments=listOf("mission_osm_node_42_123.jpg"))
        val restored=ObjectivePhotoPolicy.restoredObjective(id,listOf(note))!!
        assertEquals("Old fort",restored.name)
        assertEquals(25.0,restored.latitude,0.0)
        assertEquals("https://www.openstreetmap.org/node/42",restored.source)
        assertNull(ObjectivePhotoPolicy.restoredObjective("osm_node_4",listOf(note)))
        assertNull(ObjectivePhotoPolicy.restoredObjective("dining_x",listOf(note)))
    }
}
