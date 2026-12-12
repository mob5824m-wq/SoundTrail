package mob5824.soundtrail.app.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import java.io.ByteArrayOutputStream

class VectorTileMapTest {

    @Test fun `vector tile providers use HTTPS open-source endpoints and route through shared Http transport`() {
        assertEquals("https://tiles.openfreemap.org/planet", VectorTileMap.PRIMARY_PROVIDER.tileJsonUrl)
        assertEquals("https://tiles.versatiles.org/tiles/osm/tiles.json", VectorTileMap.FALLBACK_PROVIDER.tileJsonUrl)
        assertTrue(VectorTileMap.PROVIDERS.all { it.tileJsonUrl.startsWith("https://") })

        val rotated = VectorTileMap.orderedProviders(1)
        assertEquals(VectorTileMap.FALLBACK_PROVIDER, rotated.first().second)
        assertEquals(VectorTileMap.PROVIDERS.size, rotated.size)

        val mapSource = MainSources.read("ui/PinMapView.kt")
        val tileSource = MainSources.read("ui/VectorTileMap.kt")
        val httpSource = MainSources.read("integrations/Http.kt")
        assertFalse("PinMapView should not fetch CARTO tiles", mapSource.contains("cartocdn.com"))
        assertTrue("VectorTileMap must use shared httpRequest", tileSource.contains("httpRequest("))
        assertTrue("VectorTileMap must use shared httpRequestBytes", tileSource.contains("httpRequestBytes("))
        assertTrue("VectorTileMap must require HTTPS", tileSource.contains("TransportRule.HTTPS"))
        assertTrue(
            "httpRequestBytes must also enforce no redirects",
            httpSource.indexOf("instanceFollowRedirects = false", startIndex = httpSource.indexOf("httpRequestBytes")) >= 0
        )
    }

    @Test fun `parseTileJson handles absolute OpenFreeMap and relative VersaTiles templates and rejects http`() {
        val openFreeMap = VectorTileMap.parseTileJson(
            """{"tiles":["https://tiles.openfreemap.org/planet/20261122/{z}/{x}/{y}.pbf"],"minzoom":0,"maxzoom":14}""",
            VectorTileMap.PRIMARY_PROVIDER.tileJsonUrl
        )
        assertNotNull(openFreeMap)
        assertEquals("https://tiles.openfreemap.org/planet/20261122/{z}/{x}/{y}.pbf", openFreeMap!!.first)
        assertEquals(0, openFreeMap.second)
        assertEquals(14, openFreeMap.third)

        val versaTiles = VectorTileMap.parseTileJson(
            """{"tiles":["/tiles/osm-vector/{z}/{x}/{y}"],"minzoom":0,"maxzoom":14}""",
            VectorTileMap.FALLBACK_PROVIDER.tileJsonUrl
        )
        assertNotNull(versaTiles)
        assertEquals("https://tiles.versatiles.org/tiles/osm-vector/{z}/{x}/{y}", versaTiles!!.first)

        assertNull(
            VectorTileMap.parseTileJson(
                """{"tiles":["http://insecure.example/{z}/{x}/{y}.pbf"]}""",
                VectorTileMap.PRIMARY_PROVIDER.tileJsonUrl
            )
        )
        assertNull(VectorTileMap.parseTileJson("not json", VectorTileMap.PRIMARY_PROVIDER.tileJsonUrl))
    }

    @Test fun `tile coordinates wrap longitude across the antimeridian and walk up parent tiles`() {
        assertEquals(TileCoord(2, 3, 1), TileCoord.normalized(2, -1, 1))
        assertEquals(TileCoord(2, 0, 1), TileCoord.normalized(2, 4, 1))
        assertNull(TileCoord.normalized(2, 0, -1))
        assertNull(TileCoord.normalized(2, 0, 4))
        assertEquals(TileCoord(13, 2289, 2990), TileCoord(14, 4578, 5980).parent())
        assertNull(TileCoord(0, 0, 0).parent())
    }

    @Test fun `mvt decoder parses OpenMapTiles polygons, roads, labels, and ignores unrendered layers`() {
        val waterLayer = buildMvtLayer(
            name = "water",
            keys = listOf("class"),
            values = listOf("lake"),
            features = listOf(
                MvtTestFeature(
                    geomType = 3,
                    tags = listOf(0, 0),
                    // MoveTo(10, 10), LineTo(+90, 0), LineTo(0, +90), ClosePath
                    geometry = listOf(
                        cmd(1, 1), zz(10), zz(10),
                        cmd(2, 2), zz(90), zz(0), zz(0), zz(90),
                        cmd(7, 1)
                    )
                )
            )
        )
        val roadLayer = buildMvtLayer(
            name = "transportation",
            keys = listOf("class"),
            values = listOf("primary"),
            features = listOf(
                MvtTestFeature(
                    geomType = 2,
                    tags = listOf(0, 0),
                    geometry = listOf(
                        cmd(1, 1), zz(50), zz(100),
                        cmd(2, 1), zz(200), zz(-20)
                    )
                )
            )
        )
        val placeLayer = buildMvtLayer(
            name = "place",
            keys = listOf("class", "name", "name:en", "rank"),
            values = listOf("city", "Москва", "Moscow", 2L),
            features = listOf(
                MvtTestFeature(
                    geomType = 1,
                    tags = listOf(0, 0, 1, 1, 2, 2, 3, 3),
                    geometry = listOf(cmd(1, 1), zz(2048), zz(1024))
                )
            )
        )
        val ignoredLayer = buildMvtLayer(
            name = "housenumber",
            keys = listOf("housenumber"),
            values = listOf("42"),
            features = listOf(
                MvtTestFeature(
                    geomType = 1,
                    tags = listOf(0, 0),
                    geometry = listOf(cmd(1, 1), zz(100), zz(100))
                )
            )
        )

        val tileBytes = buildMvtTile(listOf(roadLayer, ignoredLayer, waterLayer, placeLayer))
        val tile = MvtDecoder.decode(tileBytes, TileCoord(14, 4578, 5980))
        assertNotNull(tile)
        tile!!

        // Painter's order places water polygons before roads regardless of layer order in the PBF.
        assertEquals(2, tile.shapes.size)
        assertEquals(VectorFeatureKind.WATER_AREA, tile.shapes[0].kind)
        assertEquals(1, tile.shapes[0].rings.size)
        assertArrayEquals(intArrayOf(10, 10, 100, 10, 100, 100), tile.shapes[0].rings[0])

        assertEquals(VectorFeatureKind.ROAD_PRIMARY, tile.shapes[1].kind)
        assertArrayEquals(intArrayOf(50, 100, 250, 80), tile.shapes[1].rings[0])

        // Prefers name:en over local name, and skips the unrendered housenumber layer.
        assertEquals(1, tile.labels.size)
        assertEquals("Moscow", tile.labels[0].name)
        assertEquals(LabelRank.CITY, tile.labels[0].rank)
        assertEquals(2048, tile.labels[0].x)
        assertEquals(1024, tile.labels[0].y)
        assertEquals(2, tile.labels[0].priority)
    }

    @Test fun `mvt decoder also parses VersaTiles Shortbread layers and rejects malformed bytes`() {
        val streetsLayer = buildMvtLayer(
            name = "streets",
            keys = listOf("kind"),
            values = listOf("motorway"),
            features = listOf(
                MvtTestFeature(
                    geomType = 2,
                    tags = listOf(0, 0),
                    geometry = listOf(cmd(1, 1), zz(0), zz(0), cmd(2, 1), zz(500), zz(500))
                )
            )
        )
        val labelsLayer = buildMvtLayer(
            name = "place_labels",
            keys = listOf("kind", "name"),
            values = listOf("capital", "Ottawa"),
            features = listOf(
                MvtTestFeature(
                    geomType = 1,
                    tags = listOf(0, 0, 1, 1),
                    geometry = listOf(cmd(1, 1), zz(1000), zz(2000))
                )
            )
        )

        val tile = MvtDecoder.decode(
            buildMvtTile(listOf(streetsLayer, labelsLayer)),
            TileCoord(10, 290, 360),
            providerName = "VersaTiles"
        )
        assertNotNull(tile)
        tile!!
        assertEquals("VersaTiles", tile.providerName)
        assertEquals(1, tile.shapes.size)
        assertEquals(VectorFeatureKind.ROAD_MOTORWAY, tile.shapes[0].kind)
        assertEquals(1, tile.labels.size)
        assertEquals("Ottawa", tile.labels[0].name)
        assertEquals(LabelRank.CITY, tile.labels[0].rank)

        // Empty tile is valid (open ocean), while truncated/garbage protobuf is rejected cleanly.
        val empty = MvtDecoder.decode(ByteArray(0), TileCoord(14, 1000, 8000))
        assertNotNull(empty)
        assertTrue(empty!!.shapes.isEmpty())
        assertNull(MvtDecoder.decode(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0x01), TileCoord(14, 0, 0)))
    }

    @Test fun `cache falls back to ancestor tiles and enforces LRU capacity`() {
        val cache = VectorTileCache(maxEntries = 2)
        val parentCoord = TileCoord(12, 1144, 1495)
        val childCoord = TileCoord(14, 4578, 5980)
        val parentTile = VectorTile(parentCoord, 4096, emptyList(), emptyList())
        cache.put(parentTile)

        assertNull(cache.get(childCoord))
        assertEquals(parentTile, cache.findBest(childCoord))

        val childTile = VectorTile(childCoord, 4096, emptyList(), emptyList())
        cache.put(childTile)
        assertEquals(childTile, cache.findBest(childCoord))

        // Putting a third tile evicts the least-recently-used entry.
        cache.put(VectorTile(TileCoord(5, 1, 2), 4096, emptyList(), emptyList()))
        assertEquals(2, cache.size())
    }

    // ----- Minimal protobuf encoder helpers for MVT 2.1 test fixtures -----

    private data class MvtTestFeature(
        val geomType: Int,
        val tags: List<Int>,
        val geometry: List<Int>
    )

    private fun cmd(id: Int, count: Int): Int = (id and 0x7) or (count shl 3)
    private fun zz(n: Int): Int = (n shl 1) xor (n shr 31)

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    private fun writeBytesField(out: ByteArrayOutputStream, fieldNumber: Int, payload: ByteArray) {
        writeVarint(out, ((fieldNumber shl 3) or 2).toLong())
        writeVarint(out, payload.size.toLong())
        out.write(payload)
    }

    private fun writePackedVarints(out: ByteArrayOutputStream, fieldNumber: Int, values: List<Int>) {
        val packed = ByteArrayOutputStream()
        for (v in values) writeVarint(packed, v.toLong() and 0xFFFFFFFFL)
        writeBytesField(out, fieldNumber, packed.toByteArray())
    }

    private fun buildMvtValue(value: Any): ByteArray {
        val out = ByteArrayOutputStream()
        when (value) {
            is String -> writeBytesField(out, 1, value.toByteArray(Charsets.UTF_8))
            is Long -> {
                writeVarint(out, ((4 shl 3) or 0).toLong())
                writeVarint(out, value)
            }
            is Boolean -> {
                writeVarint(out, ((7 shl 3) or 0).toLong())
                writeVarint(out, if (value) 1L else 0L)
            }
        }
        return out.toByteArray()
    }

    private fun buildMvtLayer(
        name: String,
        keys: List<String>,
        values: List<Any>,
        features: List<MvtTestFeature>,
        extent: Int = 4096
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writeBytesField(out, 1, name.toByteArray(Charsets.UTF_8))
        for (f in features) {
            val feat = ByteArrayOutputStream()
            writePackedVarints(feat, 2, f.tags)
            writeVarint(feat, ((3 shl 3) or 0).toLong())
            writeVarint(feat, f.geomType.toLong())
            writePackedVarints(feat, 4, f.geometry)
            writeBytesField(out, 2, feat.toByteArray())
        }
        for (k in keys) writeBytesField(out, 3, k.toByteArray(Charsets.UTF_8))
        for (v in values) writeBytesField(out, 4, buildMvtValue(v))
        writeVarint(out, ((5 shl 3) or 0).toLong())
        writeVarint(out, extent.toLong())
        return out.toByteArray()
    }

    private fun buildMvtTile(layers: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for (layer in layers) writeBytesField(out, 3, layer)
        return out.toByteArray()
    }
}
