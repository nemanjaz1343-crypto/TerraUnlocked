package com.terraunlocked

import org.junit.Assert.*
import org.junit.Test

class DubaiMetroCatalogTest {
    @Test fun allOperatingStationsAreBundledOnce() {
        val rows=DubaiMetroCatalog.rows
        assertEquals(53,rows.size)
        assertEquals(53,rows.map{it.second.name}.distinct().size)
        val codes=rows.flatMap{it.first.split(" / ")}
        assertEquals(35,codes.count{it.startsWith("R")})
        assertEquals(20,codes.count{it.startsWith("G")})
        assertEquals(55,codes.distinct().size)
        assertTrue(rows.all{it.second.lat in 24.9..25.4 && it.second.lon in 55.0..55.5})
        assertEquals("Red + Green Line",DubaiMetroCatalog.lines(rows.single{it.second.name=="Union"}.second))
        assertEquals("R73",DubaiMetroCatalog.code(rows.single{it.second.name=="Jumeirah Golf Estates"}.second))
    }
}
