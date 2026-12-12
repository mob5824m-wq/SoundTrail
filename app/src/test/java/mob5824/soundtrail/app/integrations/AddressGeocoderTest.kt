package mob5824.soundtrail.app.integrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources

class AddressGeocoderTest {

    @Test fun `address queries are normalized and gated at three characters`() {
        assertEquals("350 5th Ave New York", AddressGeocoder.normalizeQuery("  350   5th Ave\nNew York  "))
        assertFalse(AddressGeocoder.shouldAutoSearch(""))
        assertFalse(AddressGeocoder.shouldAutoSearch("ab"))
        assertTrue(AddressGeocoder.shouldAutoSearch("abc"))
        assertTrue(AddressGeocoder.shouldAutoSearch("  abc  "))
    }

    @Test fun `photon and nominatim urls stay strictly https and encode queries`() {
        val photon = AddressGeocoder.photonUrl("350 5th Ave, NY")
        val nominatim = AddressGeocoder.nominatimUrl("350 5th Ave, NY")
        assertTrue(photon.startsWith("https://photon.komoot.io/api/?"))
        assertTrue(nominatim.startsWith("https://nominatim.openstreetmap.org/search?"))
        assertTrue(photon.contains("q=350+5th+Ave%2C+NY"))
        assertTrue(nominatim.contains("format=jsonv2"))
    }

    @Test fun `photon geojson swaps lon-lat into GeoPoint and collapses duplicate osm nodes`() {
        val sample = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "geometry": { "type": "Point", "coordinates": [-73.9856589, 40.7484421] },
                  "properties": {
                    "name": "Empire State Building",
                    "housenumber": "350",
                    "street": "5th Avenue",
                    "city": "New York",
                    "state": "NY",
                    "country": "United States"
                  }
                },
                {
                  "geometry": { "type": "Point", "coordinates": [-73.9856600, 40.7484400] },
                  "properties": {
                    "name": "Empire State Building",
                    "housenumber": "350",
                    "street": "5th Avenue",
                    "city": "New York",
                    "state": "NY",
                    "country": "United States"
                  }
                },
                {
                  "geometry": { "type": "Point", "coordinates": [-122.0846, 37.4218] },
                  "properties": {
                    "housenumber": "1600",
                    "street": "Amphitheatre Parkway",
                    "city": "Mountain View",
                    "state": "CA",
                    "country": "United States"
                  }
                },
                {
                  "geometry": { "type": "Point", "coordinates": [250.0, 95.0] },
                  "properties": { "name": "Impossible Point" }
                }
              ]
            }
        """.trimIndent()

        val matches = AddressGeocoder.parsePhoton(sample)
        assertEquals(2, matches.size)

        assertEquals("Empire State Building", matches[0].label)
        assertEquals("350 5th Avenue, New York, NY, United States", matches[0].detail)
        assertEquals(40.7484421, matches[0].point.latitude, 1e-6)
        assertEquals(-73.9856589, matches[0].point.longitude, 1e-6)

        assertEquals("1600 Amphitheatre Parkway", matches[1].label)
        assertEquals("Mountain View, CA, United States", matches[1].detail)
    }

    @Test fun `nominatim array parses coordinates and formats clean address lines`() {
        val sample = """
            [
              {
                "lat": "51.5237629",
                "lon": "-0.1584743",
                "name": "Sherlock Holmes Museum",
                "display_name": "Sherlock Holmes Museum, 221b, Baker Street, London, United Kingdom",
                "address": {
                  "house_number": "221b",
                  "road": "Baker Street",
                  "city": "London",
                  "country": "United Kingdom"
                }
              }
            ]
        """.trimIndent()

        val matches = AddressGeocoder.parseNominatim(sample)
        assertEquals(1, matches.size)
        assertEquals("Sherlock Holmes Museum", matches[0].label)
        assertEquals("221b Baker Street, London, United Kingdom", matches[0].detail)
        assertEquals(51.5237629, matches[0].point.latitude, 1e-6)
        assertEquals(-0.1584743, matches[0].point.longitude, 1e-6)
    }

    @Test fun `address geocoder uses httpRequest with HTTPS transport only`() {
        val source = MainSources.read("integrations/AddressGeocoder.kt")
        assertTrue(source.contains("httpRequest("))
        assertTrue(source.contains("TransportRule.HTTPS"))
        assertFalse(source.contains("TransportRule.JELLYFIN"))
        assertFalse(source.contains("http://"))
    }
}
