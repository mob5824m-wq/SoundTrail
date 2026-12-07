package tech.egrie.soundtrail.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.egrie.soundtrail.MainSources
import tech.egrie.soundtrail.data.GeoPoint

class OverpassMapTest {

    @Test fun `map endpoint points to overpass-api over HTTPS and removes CARTO`() {
        assertEquals("https://overpass-api.de/api/interpreter", OverpassMap.ENDPOINT)
        val mapSource = MainSources.read("ui/PinMapView.kt")
        val overpassSource = MainSources.read("ui/OverpassMap.kt")
        assertFalse("PinMapView should no longer fetch CARTO tiles", mapSource.contains("cartocdn.com"))
        assertTrue("OverpassMap must route through shared httpRequest", overpassSource.contains("httpRequest("))
        assertTrue("OverpassMap must require HTTPS", overpassSource.contains("TransportRule.HTTPS"))
    }

    @Test fun `viewportBounds computes valid south-west-north-east bounds around the center`() {
        val center = GeoPoint(43.6532, -79.3832)
        val bounds = OverpassMap.viewportBounds(center, zoom = 15.0, width = 1080.0, height = 1800.0)
        assertNotNull(bounds)
        bounds!!
        assertTrue(bounds.isValid)
        assertTrue(center.latitude in bounds.south..bounds.north)
        assertTrue(center.longitude in bounds.west..bounds.east)
        assertTrue(bounds.latSpan in 0.01..0.1)
        assertTrue(bounds.lonSpan in 0.01..0.1)
        assertNull(OverpassMap.viewportBounds(center, 15.0, 0.0, 100.0))
    }

    @Test fun `detailFor refuses world zooms and steps down when a screen is too wide`() {
        val streetBox = OverpassBounds(43.64, -79.40, 43.67, -79.36)
        assertNull(OverpassMap.detailFor(3.0, OverpassBounds(-60.0, -120.0, 60.0, 120.0)))
        assertEquals(OverpassDetail.BUILDING, OverpassMap.detailFor(16.5, streetBox))
        assertEquals(OverpassDetail.STREET, OverpassMap.detailFor(14.5, streetBox))
        assertEquals(OverpassDetail.CITY, OverpassMap.detailFor(12.0, OverpassBounds(43.5, -79.6, 43.8, -79.2)))
        assertEquals(OverpassDetail.REGIONAL, OverpassMap.detailFor(9.5, OverpassBounds(43.0, -80.5, 44.5, -78.5)))
        assertEquals(OverpassDetail.OVERVIEW, OverpassMap.detailFor(7.0, OverpassBounds(40.0, -85.0, 48.0, -73.0)))

        // A very wide box at street zoom steps down to the coarsest tier whose cap fits it.
        val wideBox = OverpassBounds(43.0, -80.0, 43.5, -79.4)
        assertEquals(OverpassDetail.CITY, OverpassMap.detailFor(15.0, wideBox))
    }

    @Test fun `buildQuery formats Overpass QL with inline geometry and bounded caps`() {
        val bounds = OverpassBounds(43.64000, -79.40000, 43.67000, -79.36000)
        val streetQuery = OverpassMap.buildQuery(bounds, OverpassDetail.STREET)
        assertTrue(streetQuery.startsWith("[out:json][timeout:15][maxsize:2097152][bbox:43.64000,-79.40000,43.67000,-79.36000];"))
        assertTrue(streetQuery.endsWith("out geom qt;"))
        assertTrue(streetQuery.contains("way[\"highway\""))
        assertFalse("street tier should omit buildings", streetQuery.contains("way[\"building\"]"))

        val buildingQuery = OverpassMap.buildQuery(bounds, OverpassDetail.BUILDING)
        assertTrue(buildingQuery.contains("way[\"building\"]"))

        val overviewQuery = OverpassMap.buildQuery(
            OverpassBounds(35.0, -90.0, 50.0, -70.0),
            OverpassDetail.OVERVIEW
        )
        assertFalse("overview tier should not fetch road ways", overviewQuery.contains("way[\"highway\""))
        assertTrue(overviewQuery.contains("node[\"place\"=\"city\"]"))
    }

    @Test fun `parseResponse extracts ordered ways and places and rejects HTML error bodies`() {
        val bounds = OverpassBounds(43.64, -79.40, 43.67, -79.36)
        assertNull(OverpassMap.parseResponse("<html><body>Too Many Requests</body></html>", bounds, OverpassDetail.STREET))
        assertNull(OverpassMap.parseResponse("", bounds, OverpassDetail.STREET))

        val payload = """
            {
              "elements": [
                {
                  "type": "way",
                  "id": 101,
                  "tags": { "highway": "primary", "name": "Queen St W" },
                  "geometry": [
                    { "lat": 43.648, "lon": -79.395 },
                    { "lat": 43.650, "lon": -79.380 }
                  ]
                },
                {
                  "type": "way",
                  "id": 102,
                  "tags": { "leisure": "park", "name": "Trinity Bellwoods" },
                  "geometry": [
                    { "lat": 43.645, "lon": -79.415 },
                    { "lat": 43.649, "lon": -79.415 },
                    { "lat": 43.649, "lon": -79.410 },
                    { "lat": 43.645, "lon": -79.415 }
                  ]
                },
                {
                  "type": "node",
                  "id": 201,
                  "lat": 43.6532,
                  "lon": -79.3832,
                  "tags": { "place": "city", "name": "Toronto" }
                },
                {
                  "type": "node",
                  "id": 202,
                  "lat": 43.647,
                  "lon": -79.412,
                  "tags": { "place": "neighbourhood", "name": "Queen West" }
                }
              ]
            }
        """.trimIndent()

        val snapshot = OverpassMap.parseResponse(payload, bounds, OverpassDetail.STREET)
        assertNotNull(snapshot)
        snapshot!!
        assertEquals(2, snapshot.ways.size)
        // Painter's order: park polygon renders before primary road.
        assertEquals(MapFeatureKind.PARK, snapshot.ways[0].kind)
        assertTrue(snapshot.ways[0].closed)
        assertEquals(MapFeatureKind.ROAD_PRIMARY, snapshot.ways[1].kind)
        assertFalse(snapshot.ways[1].closed)

        assertEquals(2, snapshot.places.size)
        assertEquals(PlaceRank.CITY, snapshot.places[0].rank)
        assertEquals("Toronto", snapshot.places[0].name)
        assertEquals(PlaceRank.NEIGHBOURHOOD, snapshot.places[1].rank)
    }

    @Test fun `cache reports coverage and deduplicates overlapping snapshots`() {
        val cache = OverpassCache(maxEntries = 4)
        val outer = OverpassBounds(43.60, -79.45, 43.70, -79.30)
        val inner = OverpassBounds(43.63, -79.41, 43.67, -79.35)
        val road = MapWay(
            id = 55L,
            kind = MapFeatureKind.ROAD_PRIMARY,
            closed = false,
            points = listOf(GeoPoint(43.65, -79.39), GeoPoint(43.66, -79.38)),
            minLat = 43.65,
            maxLat = 43.66,
            minLon = -79.39,
            maxLon = -79.38
        )
        cache.put(OverpassSnapshot(outer, OverpassDetail.STREET, listOf(road), emptyList()))

        assertTrue(cache.isCovered(inner, OverpassDetail.STREET))
        assertTrue(cache.isCovered(inner, OverpassDetail.CITY))
        assertFalse(cache.isCovered(inner, OverpassDetail.BUILDING))

        // Adding a higher-detail snapshot with the same road id deduplicates cleanly.
        cache.put(OverpassSnapshot(inner, OverpassDetail.BUILDING, listOf(road), emptyList()))
        assertEquals(1, cache.collectWays(inner).size)
    }
}
