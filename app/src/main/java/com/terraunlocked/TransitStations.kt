package com.terraunlocked

import android.content.Context

data class TransitStation(val name:String,val lat:Double,val lon:Double)

/** Operating Dubai Metro stations, not future Blue Line or tram stops.
 * Names/codes: RTA metro stations map, checked 2026-12-12.
 * Coordinates: Metroly OSM snapshot 2026-11-12, ODbL 1.0,
 * https://metroly.zzxxccvv.com/data/dubai-v1.json
 * © OpenStreetMap contributors https://www.openstreetmap.org/copyright
 * R73 supplemental station point: https://global.yometro.com/station-jumeirah-golf-estates-dubai
 * Station centre, not a verified pedestrian entrance.
 */
internal object DubaiMetroCatalog {
    val rows="""R11|Centrepoint|25.230275|55.391107
R12|Emirates|25.241066|55.365674
R13|Airport Terminal 3|25.245032|55.359484
R14|Airport Terminal 1|25.248485|55.352341
R15|Al Garhoud|25.249482|55.339970
R16|City Centre Deira|25.254649|55.330255
R17|Al Rigga|25.263351|55.323880
R18 / G20|Union|25.266182|55.313753
R19 / G26|BurJuman|25.254696|55.304018
R20|ADCB|25.244594|55.298252
R21|max|25.233523|55.292167
R22|World Trade Center|25.224849|55.285090
R23|Emirates Towers|25.217216|55.279874
R24|Financial Centre|25.210903|55.275512
R25|Burj Khalifa / Dubai Mall|25.201429|55.269595
R26|Business Bay|25.191270|55.260391
R29|Garmin|25.155641|55.228521
R31|Equiti|25.126689|55.207926
R32|Mall of the Emirates|25.121217|55.200450
R33|InsuranceMarket|25.114770|55.190899
R34|Dubai Internet City|25.102187|55.173886
R35|Al Fardan Exchange|25.088912|55.158191
R36|Sobha Realty|25.079956|55.147591
R37|DMCC|25.070875|55.138707
R38|National Paints|25.057908|55.127322
R39|Ibn Battuta|25.046665|55.117504
R40|Energy|25.026311|55.101302
R41|Danube|25.001287|55.095721
R42|Life Pharmacy|24.977858|55.091191
R70|The Gardens|25.043492|55.135007
R71|Discovery Gardens|25.035238|55.145403
R72|Al Furjan|25.030456|55.152217
R73|Jumeirah Golf Estates|25.01778|55.16272
R74|Dubai Investment Park|25.005124|55.155594
R76|EXPO 2020|24.963589|55.145949
G11|e&|25.254701|55.401281
G12|Al Qusais|25.262743|55.387269
G13|Dubai Airport Free Zone|25.269825|55.375157
G14|Al Nahda|25.273207|55.369477
G15|Stadium|25.277913|55.361464
G16|Al Qiyadah|25.277571|55.352622
G17|Abu Hail|25.275415|55.346439
G18|Abu Baker Al Siddique|25.270893|55.332756
G19|Salah Al Din|25.270314|55.320828
G21|Baniyas Square|25.269177|55.307608
G22|Gold Souq|25.276141|55.301673
G23|Al Ras|25.268774|55.293625
G24|Al Gubaiba|25.265035|55.288942
G25|Sharaf DG|25.258214|55.297478
G27|Oud Metha|25.243929|55.315895
G28|Dubai Healthcare City|25.230954|55.322619
G29|Al Jadaf|25.224894|55.333727
G30|Creek|25.218857|55.339069""".lineSequence().map{line->
        val p=line.split('|')
        p[0] to TransitStation(p[1],p[2].toDouble(),p[3].toDouble())
    }.toList()
    val stations=rows.map{it.second}
    fun code(station:TransitStation)=rows.firstOrNull{it.second==station}?.first.orEmpty()
    fun lines(station:TransitStation)=code(station).let {
        when {it.contains(" / ")->"Red + Green Line";it.startsWith("R")->"Red Line";else->"Green Line"}
    }
}
class TransitStations(private val context:Context) {
    // Complete bundled catalogue takes precedence over partial legacy caches.
    fun load():List<TransitStation> = DubaiMetroCatalog.stations
    fun refresh():List<TransitStation> = load()
}
