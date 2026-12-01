package com.md12ali.sakinah

import com.md12ali.sakinah.core.location.*
private fun ok(n: String, b: Boolean) = org.junit.Assert.assertTrue(n, b)

class FiveMileListTest {
    private fun m(id: String, name: String, lat: Double, lon: Double, src: String = "osm") =
        NearbyMosque(id, name, lat, lon, distanceKm = Places.distanceKm(51.52, -0.07, lat, lon), source = src)

    @org.junit.Test fun keepsDifferentMosquesOnTheSameStreet() {
        val a = m("osm_1", "Masjid Al-Huda", 51.5200, -0.0700)
        val b = m("osm_2", "Jamia Masjid Bilal", 51.5208, -0.0700)   // ~90 m away, different name
        val c = m("google_x", "Al Huda Mosque", 51.5201, -0.0701, "google") // same building as a
        val r = NearbyMosqueParsers.mergeAll(listOf(listOf(c), listOf(a, b)))
        ok("two buildings kept, duplicate folded: $r", r.size == 2)
    }

    @org.junit.Test fun showsEveryMosqueWithinFiveMilesOrTheNearestOnes() {
        val near = (1..40).map { m("osm_$it", "Masjid $it", 51.52 + it * 0.001, -0.07) }   // all < 5 miles
        val far = m("osm_far", "Far Masjid", 52.2, -0.07)
        val list = NearbyMosqueParsers.withinRadius(near + far)
        ok("all 40 within 5 miles, far one hidden", list.size == 40 && list.none { it.id == "osm_far" })
        val onlyFar = NearbyMosqueParsers.withinRadius(listOf(far, m("osm_far2", "Far 2", 52.5, -0.07)))
        ok("none near -> nearest further ones shown, closest first", onlyFar.size == 2 && onlyFar[0].id == "osm_far")
    }

    @org.junit.Test fun parsesPhotonAndGooglePlaces() {
        val photon = """{"features":[
          {"geometry":{"coordinates":[-0.0652,51.5176]},"properties":{"osm_id":5,"osm_type":"N","osm_value":"place_of_worship","name":"East London Mosque","street":"Whitechapel Road","city":"London"}},
          {"geometry":{"coordinates":[-0.06,51.51]},"properties":{"osm_id":6,"osm_type":"W","osm_value":"restaurant","name":"Pizza Place"}}]}"""
        val p = NearbyMosqueParsers.parsePhoton(photon, 51.52, -0.07)
        ok("photon keeps mosque, drops restaurant", p.size == 1 && p[0].name == "East London Mosque" && p[0].address == "Whitechapel Road, London")
        val g = """{"places":[{"id":"ChIJ1","displayName":{"text":"Brick Lane Mosque"},"formattedAddress":"59 Brick Ln, London","location":{"latitude":51.5205,"longitude":-0.0716}}],"nextPageToken":"abc"}"""
        val (list, next) = NearbyMosqueParsers.parseGooglePlaces(g, 51.52, -0.07)
        ok("google parsed", list.size == 1 && list[0].id == "google_ChIJ1" && next == "abc")
        ok("overpass query uses radius", NearbyMosqueParsers.overpassQuery(51.5, -0.1, 8047).contains("around:8047"))
    }
}
