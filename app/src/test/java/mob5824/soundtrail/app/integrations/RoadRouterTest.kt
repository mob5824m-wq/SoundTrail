package mob5824.soundtrail.app.integrations

import mob5824.soundtrail.app.data.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadRouterTest {

    @Test fun `osrmUrl stays strictly https and formats lon-lat in US locale`() {
        val from = GeoPoint(43.65001, -79.38002)
        val to = GeoPoint(43.67003, -79.39004)
        val url = RoadRouter.osrmUrl(from, to)
        assertTrue(url.startsWith("https://router.project-osrm.org/route/v1/driving/"))
        assertTrue(url.contains("-79.38002,43.65001;-79.39004,43.67003"))
        assertTrue(url.contains("geometries=geojson"))
    }

    @Test fun `parseOsrmRoute swaps lon-lat to GeoPoint and anchors pin endpoints`() {
        val from = GeoPoint(43.6500, -79.3800)
        val to = GeoPoint(43.6540, -79.3820)
        val json = """
            {
              "code": "Ok",
              "routes": [
                {
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [
                      [-79.3802, 43.6501],
                      [-79.3810, 43.6520],
                      [-79.3819, 43.6539]
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val points = RoadRouter.parseOsrmRoute(json, from, to)
        assertNotNull(points)
        assertEquals(from, points!!.first())
        assertEquals(to, points.last())
        assertEquals(5, points.size)
        assertEquals(43.6520, points[2].latitude, 1e-6)
        assertEquals(-79.3810, points[2].longitude, 1e-6)
    }

    @Test fun `parseOsrmRoute returns null when no road is nearby or code is not Ok`() {
        val from = GeoPoint(43.6500, -79.3800)
        val to = GeoPoint(43.6540, -79.3820)

        assertNull(RoadRouter.parseOsrmRoute("""{"code":"NoRoute","routes":[]}""", from, to))

        // Road snapped > 1.5 km away from destination -> not applicable, fall back to straight line.
        val farSnap = """
            {
              "code": "Ok",
              "routes": [
                {
                  "geometry": {
                    "type": "LineString",
                    "coordinates": [
                      [-79.3800, 43.6500],
                      [-79.3820, 43.6900]
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        assertNull(RoadRouter.parseOsrmRoute(farSnap, from, to))
    }

    @Test fun `midpointOf finds the geographic arc-length midpoint on a curved road`() {
        // L-shaped route: 1 km north then 1 km east -> midpoint is right at the corner!
        val a = GeoPoint(43.6500, -79.3800)
        val corner = GeoPoint(43.6590, -79.3800)
        val b = GeoPoint(43.6590, -79.3676)
        val mid = RoadRouter.midpointOf(listOf(a, corner, b))
        assertTrue("Midpoint should lie close to the road corner", mid.distanceTo(corner) < 50.0)
    }
}
