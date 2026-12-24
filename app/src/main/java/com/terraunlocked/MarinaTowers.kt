package com.terraunlocked

import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hand-made shapes for the best known Dubai Marina towers, built from stacked prisms.
 * Footprints © OpenStreetMap contributors (ODbL). Proportions are estimated from photographs.
 */
internal object MarinaTowers {
    /** One vertical stretch of a tower. Pairs run from its bottom to its top. */
    class Form(
        val from: Double, val to: Double,
        val steps: Int = 1,
        val scale: Pair<Double, Double> = 1.0 to 1.0,
        /** Above 1 the change comes late (convex), below 1 early (concave). */
        val curve: Double = 1.0,
        val dome: Boolean = false,
        /** Radius in metres; replaces the footprint with a circle. */
        val circle: Double? = null,
        /** Metres cut from every corner. */
        val chamfer: Double = 0.0,
        /** Clockwise turn in degrees, seen from above. */
        val twist: Pair<Double, Double> = 0.0 to 0.0,
        /** Share of the depth that is kept, measured from the side facing [facing]. */
        val keep: Pair<Double, Double> = 1.0 to 1.0,
        /** Width in metres of a slot that splits the form along [facing]. */
        val slot: Double = 0.0,
        val facing: Double = 0.0
    )

    class Tower(
        val name: String, val height: Double,
        /** OSM ways in the tiles that this shape replaces. */
        val replaces: List<Long>,
        val footprint: List<Point>, val forms: List<Form>
    )

    class Prism(val tower: Int, val ring: List<Point>, val base: Double, val top: Double)

    private fun ring(vararg lonLat: Double) = lonLat.toList().chunked(2) { Point.fromLngLat(it[0], it[1]) }
    private fun mast(from: Double, to: Double) = Form(from, to, circle = 1.3)

    val all = listOf(
        Tower("Cayan Tower", 306.4, listOf(195527255),
            ring(55.1451549,25.0870896, 55.1449035,25.0868126, 55.1451867,25.0866017, 55.1454381,25.0868787, 55.1451549,25.0870896),
            listOf(Form(0.0, 300.0, 73, chamfer = 5.0, twist = 0.0 to 90.0),
                Form(300.0, 306.4, chamfer = 5.0, scale = .9 to .9, twist = 90.0 to 90.0))),
        Tower("Princess Tower", 414.0, listOf(186351092, 295954577, 288039567, 295954576),
            ring(55.1467823,25.0888928, 55.1464991,25.0886413, 55.1467612,25.0883992, 55.1470445,25.0886508, 55.1467823,25.0888928),
            listOf(Form(0.0, 290.0, chamfer = 4.0), Form(290.0, 294.0, scale = 1.03 to 1.03, chamfer = 4.0),
                Form(294.0, 350.0, scale = .9 to .9, chamfer = 6.0), Form(350.0, 357.0, 2, scale = .84 to .76, chamfer = 7.0),
                Form(357.0, 363.0, circle = 17.5), Form(363.0, 366.0, circle = 19.0), Form(366.0, 372.0, circle = 17.0),
                Form(372.0, 389.0, 9, dome = true, circle = 16.0), Form(389.0, 393.0, circle = 3.0), mast(393.0, 414.0))),
        Tower("Elite Residence", 380.5, listOf(186351080, 186351086),
            ring(55.1478737,25.0897859, 55.1476012,25.0895056, 55.1479193,25.0892520, 55.1481917,25.0895323, 55.1478737,25.0897859),
            listOf(Form(0.0, 285.0, chamfer = 4.0), Form(285.0, 322.0, scale = .93 to .93, chamfer = 9.0),
                Form(322.0, 330.0, 4, scale = .93 to .74, curve = 1.6, chamfer = 9.0),
                Form(330.0, 360.0, 12, scale = .66 to .36, curve = .6, chamfer = 6.0),
                Form(360.0, 363.0, scale = .44 to .44, chamfer = 6.0),
                Form(363.0, 370.0, 5, dome = true, circle = 6.5), mast(370.0, 380.5))),
        Tower("Marina 101", 425.0, listOf(195527261),
            ring(55.1486133,25.0893085, 55.1483477,25.0890263, 55.1486355,25.0888041, 55.1489012,25.0890863, 55.1486133,25.0893085),
            listOf(Form(0.0, 262.0, chamfer = 4.0), Form(262.0, 355.0, scale = .95 to .95, chamfer = 6.0),
                Form(355.0, 361.0, scale = .88 to .88, chamfer = 6.0),
                Form(361.0, 405.0, 14, scale = .86 to .48, curve = 1.2, chamfer = 5.0),
                Form(405.0, 425.0, 7, scale = .36 to .14, chamfer = 2.0))),
        Tower("The Marina Torch", 352.0, listOf(1491743600),
            ring(55.1476984,25.0879820, 55.1474471,25.0877059, 55.1471485,25.0879289, 55.1473997,25.0882049, 55.1476984,25.0879820),
            listOf(Form(0.0, 200.0, chamfer = 6.0), Form(200.0, 204.0, scale = .96 to .96, chamfer = 6.0),
                Form(204.0, 308.0, chamfer = 6.0), Form(308.0, 316.0, 2, scale = .9 to .8, chamfer = 8.0),
                Form(316.0, 325.0, circle = 13.0), Form(325.0, 331.0, 4, dome = true, circle = 12.0),
                Form(331.0, 336.0, circle = 6.0), mast(336.0, 352.0))),
        Tower("DAMAC Residenze", 335.0, listOf(574137549),
            ring(55.1452530,25.0874717, 55.1454919,25.0876678, 55.1458574,25.0873025, 55.1456184,25.0871065, 55.1452530,25.0874717),
            listOf(Form(0.0, 160.0, chamfer = 6.0),
                Form(160.0, 335.0, 42, chamfer = 6.0, keep = 1.0 to .16, curve = 2.4, facing = 228.0))),
        Tower("Ciel Dubai Marina", 377.0, listOf(1557287028),
            ring(55.1445531,25.0874570, 55.1446334,25.0874583, 55.1447048,25.0874224, 55.1447465,25.0873588, 55.1447471,25.0872849,
                55.1447065,25.0872208, 55.1446357,25.0871839, 55.1445547,25.0871842, 55.1444853,25.0872207, 55.1444450,25.0872837,
                55.1444446,25.0873565, 55.1444841,25.0874198, 55.1445531,25.0874570),
            listOf(Form(0.0, 90.0, 10, scale = .93 to 1.08, slot = 7.0, facing = 90.0),
                Form(90.0, 240.0, scale = 1.08 to 1.08, slot = 7.0, facing = 90.0),
                Form(240.0, 350.0, 14, scale = 1.08 to .86, curve = 1.6, slot = 7.0, facing = 90.0),
                Form(0.0, 312.0, scale = .82 to .82), Form(350.0, 368.0, 4, scale = .86 to .76), mast(368.0, 377.0))),
        Tower("Emirates Crown", 296.0, listOf(110407477),
            ring(55.1462235,25.0882537, 55.1464758,25.0885152, 55.1467901,25.0882664, 55.1465378,25.0880049, 55.1462235,25.0882537),
            listOf(Form(0.0, 262.0, chamfer = 5.0), Form(262.0, 270.0, scale = .9 to .9, chamfer = 8.0),
                Form(270.0, 276.0, scale = .74 to .74, chamfer = 8.0),
                Form(276.0, 290.0, 7, dome = true, scale = .66 to .0, chamfer = 9.0), mast(290.0, 296.0))),
        Tower("Dubai Marriott Harbour Hotel & Suites", 256.0, listOf(110407479),
            ring(55.1457210,25.0879387, 55.1459934,25.0881758, 55.1462668,25.0879183, 55.1459943,25.0876812, 55.1457210,25.0879387),
            listOf(Form(0.0, 212.0, chamfer = 6.0), Form(212.0, 226.0, scale = .9 to .9, chamfer = 9.0),
                Form(226.0, 246.0, 9, dome = true, circle = 16.0), mast(246.0, 256.0)))
    )

    /** Tile feature ids are the OSM way id followed by 2. */
    val replacedTileIds: List<Long> = all.flatMap { it.replaces }.map { it * 10 + 2 }

    /** Full shapes for close views, about a third of the layers from further away. */
    fun prisms(near: Boolean): List<Prism> = all.flatMapIndexed { index, tower ->
        val metres = Metres(tower.footprint)
        tower.forms.flatMap { form ->
            val steps = if (near || form.steps < 4) form.steps else (form.steps / 3.0).roundToInt().coerceAtLeast(2)
            val height = (form.to - form.from) / steps
            (0 until steps).flatMap { step ->
                shape(form, metres.local, step, steps).filter { it.size >= 4 }.map {
                    Prism(index, metres.degrees(it), form.from + step * height, form.from + (step + 1) * height)
                }
            }
        }
    }

    fun geoJson(near: Boolean): FeatureCollection = FeatureCollection.fromFeatures(prisms(near).map { prism ->
        Feature.fromGeometry(Polygon.fromLngLats(listOf(prism.ring))).apply {
            addNumberProperty("tower", prism.tower)
            addNumberProperty("render_height", prism.top)
            addNumberProperty("render_min_height", prism.base)
        }
    })

    /** The whole tower behind a tapped layer, so selection never sees a single slice. */
    fun whole(feature: Feature): Feature {
        val tower = all.getOrNull(feature.takeIf { it.hasNonNullValueForProperty("tower") }
            ?.getNumberProperty("tower")?.toInt() ?: return feature) ?: return feature
        return Feature.fromGeometry(Polygon.fromLngLats(listOf(tower.footprint)), null,
            (tower.replaces.first() * 10 + 2).toString()).apply {
            addNumberProperty("render_height", tower.height)
            addStringProperty("name", tower.name)
        }
    }

    private fun shape(form: Form, footprint: List<DoubleArray>, step: Int, steps: Int): List<List<DoubleArray>> {
        val t = (step + .5) / steps
        fun Pair<Double, Double>.at(progress: Double) = first + (second - first) * progress
        val scale = if (form.dome) form.scale.first * sqrt(1 - t * t) else form.scale.at(t.pow(form.curve))
        val outline = form.circle?.let { radius ->
            (0..24).map { i -> (i % 24) * Math.PI / 12 }.map { doubleArrayOf(radius * cos(it), radius * sin(it)) }
        } ?: chamfer(footprint, form.chamfer)
        val turn = Math.toRadians(-form.twist.at(if (steps == 1) 1.0 else step / (steps - 1.0)))
        var ring = outline.map {
            doubleArrayOf((it[0] * cos(turn) - it[1] * sin(turn)) * scale, (it[0] * sin(turn) + it[1] * cos(turn)) * scale)
        }
        val nx = sin(Math.toRadians(form.facing)); val ny = cos(Math.toRadians(form.facing))
        val kept = form.keep.at(t.pow(form.curve))
        if (kept < 1) {
            val depth = ring.map { it[0] * nx + it[1] * ny }
            ring = clip(ring, nx, ny, depth.max() - (depth.max() - depth.min()) * kept)
        }
        return if (form.slot > 0) listOf(clip(ring, nx, ny, form.slot / 2), clip(ring, -nx, -ny, form.slot / 2)) else listOf(ring)
    }

    private fun chamfer(ring: List<DoubleArray>, cut: Double): List<DoubleArray> {
        if (cut <= 0) return ring
        val out = ring.zipWithNext().flatMap { (a, b) ->
            val k = (cut / hypot(b[0] - a[0], b[1] - a[1])).coerceAtMost(.45)
            listOf(k, 1 - k).map { doubleArrayOf(a[0] + (b[0] - a[0]) * it, a[1] + (b[1] - a[1]) * it) }
        }
        return out + out.first()
    }

    /** Keeps the side of the ring where x*nx + y*ny >= limit. */
    private fun clip(ring: List<DoubleArray>, nx: Double, ny: Double, limit: Double): List<DoubleArray> {
        val out = mutableListOf<DoubleArray>()
        for ((a, b) in ring.zipWithNext()) {
            val da = a[0] * nx + a[1] * ny - limit
            val db = b[0] * nx + b[1] * ny - limit
            if (da >= 0) out += a
            if ((da >= 0) != (db >= 0)) {
                val k = da / (da - db)
                out += doubleArrayOf(a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k)
            }
        }
        return if (out.size < 3) emptyList() else out + out.first()
    }

    /** The footprint in metres around its centroid: x east, y north. */
    private class Metres(ring: List<Point>) {
        private val lon: Double
        private val lat: Double
        private val perLon: Double
        val local: List<DoubleArray>

        init {
            val o = ring.first()
            var area = 0.0; var x = 0.0; var y = 0.0
            for ((p, q) in ring.zipWithNext()) {
                val px = p.longitude() - o.longitude(); val py = p.latitude() - o.latitude()
                val qx = q.longitude() - o.longitude(); val qy = q.latitude() - o.latitude()
                val cross = px * qy - qx * py
                area += cross; x += (px + qx) * cross; y += (py + qy) * cross
            }
            lon = o.longitude() + x / (3 * area)
            lat = o.latitude() + y / (3 * area)
            perLon = PER_LAT * cos(Math.toRadians(lat))
            local = ring.map { doubleArrayOf((it.longitude() - lon) * perLon, (it.latitude() - lat) * PER_LAT) }
        }

        fun degrees(shape: List<DoubleArray>): List<Point> =
            shape.map { Point.fromLngLat(lon + it[0] / perLon, lat + it[1] / PER_LAT) }
    }

    private const val PER_LAT = 111_320.0
}
