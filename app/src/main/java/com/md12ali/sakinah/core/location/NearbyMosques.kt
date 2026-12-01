package com.md12ali.sakinah.core.location

import com.md12ali.sakinah.core.timetable.MiniJsonAccess

/**
 * A mosque found near the user, anywhere in the world.
 * @param mawaqitSlug set when the mosque publishes its own timetable on Mawaqit (begin + jamaat times).
 * @param todayTimes  today's begin times from the Mawaqit search result (fajr, sunrise?, dhuhr, asr, maghrib, isha).
 */
data class NearbyMosque(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val address: String? = null,
    val website: String? = null,
    val mawaqitSlug: String? = null,
    val todayTimes: List<String> = emptyList(),
    val distanceKm: Double = 0.0,
    val source: String = "osm"          // "mawaqit" | "osm" | "uk-central"
) {
    val hasTimetable: Boolean get() = mawaqitSlug != null || website != null

    /** The app can show this mosque's OWN published times (Mawaqit, or a curated UK central mosque). */
    val publishesTimetable: Boolean get() = mawaqitSlug != null || source == "uk-central"

    /** Compact one-line encoding for settings storage. */
    fun encode(): String = listOf(id, name, latitude, longitude, address.orEmpty(), website.orEmpty(), mawaqitSlug.orEmpty(), source)
        .joinToString("\u001F") { it.toString().replace("\u001F", " ").replace("\n", " ") }

    companion object {
        /** Ids of mosques found at runtime (not the app's curated UK central list). */
        fun isFound(id: String?): Boolean =
            id != null && listOf("osm_", "mawaqit_", "google_", "mine_").any { id.startsWith(it) }

        fun decode(s: String?): NearbyMosque? {
            val p = s?.split("\u001F") ?: return null
            if (p.size < 8) return null
            return NearbyMosque(
                id = p[0], name = p[1], latitude = p[2].toDoubleOrNull() ?: return null, longitude = p[3].toDoubleOrNull() ?: return null,
                address = p[4].ifBlank { null }, website = p[5].ifBlank { null }, mawaqitSlug = p[6].ifBlank { null }, source = p[7]
            )
        }
    }
}

/** Pure-Kotlin parsers for the two worldwide mosque directories (unit-tested, no Android types). */
object NearbyMosqueParsers {

    /**
     * OpenStreetMap Overpass JSON: elements with tags amenity=place_of_worship + religion=muslim.
     * Nodes carry lat/lon; ways/relations carry "center" (we request `out center`).
     */
    fun parseOverpass(json: String, fromLat: Double, fromLon: Double): List<NearbyMosque> {
        val root = MiniJsonAccess.parse(json) as? Map<*, *> ?: return emptyList()
        val elements = root["elements"] as? List<*> ?: return emptyList()
        return elements.mapNotNull { e ->
            val m = e as? Map<*, *> ?: return@mapNotNull null
            val center = m["center"] as? Map<*, *>
            val lat = num(m["lat"]) ?: num(center?.get("lat")) ?: return@mapNotNull null
            val lon = num(m["lon"]) ?: num(center?.get("lon")) ?: return@mapNotNull null
            val tags = m["tags"] as? Map<*, *> ?: emptyMap<String, Any>()
            fun t(k: String) = (tags[k] as? String)?.takeIf { it.isNotBlank() }
            val name = t("name:en") ?: t("name") ?: t("official_name") ?: t("alt_name") ?: "Mosque"
            val address = listOfNotNull(
                listOfNotNull(t("addr:housenumber"), t("addr:street")).joinToString(" ").ifBlank { null },
                t("addr:city") ?: t("addr:suburb"), t("addr:postcode")
            ).joinToString(", ").ifBlank { null }
            NearbyMosque(
                id = "osm_${m["type"]}_${m["id"]}", name = name, latitude = lat, longitude = lon,
                address = address, website = t("website") ?: t("contact:website") ?: t("url"),
                distanceKm = Places.distanceKm(fromLat, fromLon, lat, lon), source = "osm"
            )
        }.sortedBy { it.distanceKm }
    }

    /**
     * Mawaqit search (mawaqit.net/api/2.0/mosque/search?lat=&lon=). The result is a JSON array of mosques.
     * Field names are read tolerantly (the API is undocumented): name|label, slug, latitude|lat, longitude|lng|lon,
     * localisation|address, times (5 or 6 "HH:mm"), url.
     */
    fun parseMawaqitSearch(json: String, fromLat: Double, fromLon: Double): List<NearbyMosque> {
        val root = MiniJsonAccess.parse(json)
        val list = (root as? List<*>) ?: ((root as? Map<*, *>)?.let { it["data"] ?: it["mosques"] ?: it["results"] } as? List<*>) ?: return emptyList()
        return list.mapNotNull { e ->
            val m = e as? Map<*, *> ?: return@mapNotNull null
            fun s(vararg k: String) = k.firstNotNullOfOrNull { (m[it] as? String)?.takeIf { v -> v.isNotBlank() } }
            val lat = num(m["latitude"]) ?: num(m["lat"]) ?: return@mapNotNull null
            val lon = num(m["longitude"]) ?: num(m["lng"]) ?: num(m["lon"]) ?: return@mapNotNull null
            val slug = s("slug") ?: s("url")?.substringAfterLast('/')?.substringBefore('?')
            val times = (m["times"] as? List<*>)?.mapNotNull { (it as? String)?.takeIf { v -> Regex("""\d{1,2}:\d{2}""").matches(v) } }.orEmpty()
            NearbyMosque(
                id = "mawaqit_${s("uuid") ?: slug ?: "$lat,$lon"}",
                name = s("name", "label") ?: "Mosque",
                latitude = lat, longitude = lon,
                address = s("localisation", "address", "associationName"),
                website = s("site", "website"),
                mawaqitSlug = slug,
                todayTimes = times,
                distanceKm = Places.distanceKm(fromLat, fromLon, lat, lon),
                source = "mawaqit"
            )
        }.sortedBy { it.distanceKm }
    }

    /** 5 miles – the search radius people asked for. */
    const val FIVE_MILES_KM = 8.047

    /**
     * Two entries are the same building when they're within 50 m, or within 200 m and one is unnamed or the
     * names share a real word (so two different masjids on the same street both stay in the list).
     */
    fun sameMosque(a: NearbyMosque, b: NearbyMosque): Boolean {
        val d = Places.distanceKm(a.latitude, a.longitude, b.latitude, b.longitude)
        if (d < 0.05) return true
        if (d >= 0.2) return false
        if (a.name == "Mosque" || b.name == "Mosque") return true
        val wa = nameWords(a.name); val wb = nameWords(b.name)
        return wa.isNotEmpty() && wb.isNotEmpty() && (wa.intersect(wb).isNotEmpty())
    }

    private val COMMON_WORDS = setOf("masjid", "masjed", "mosque", "jamia", "jame", "jama", "islamic", "centre", "center",
        "the", "of", "and", "al", "e", "musalla", "trust", "society", "association", "community", "academy", "uk", "london")

    private fun nameWords(n: String): Set<String> =
        n.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 && it !in COMMON_WORDS }.toSet()

    /**
     * Merge directories, highest priority first: the first list wins when the same building appears twice
     * (keeps its timetable), later lists only fill in missing name/address/website.
     */
    fun merge(mawaqit: List<NearbyMosque>, osm: List<NearbyMosque>, central: List<NearbyMosque> = emptyList()): List<NearbyMosque> =
        mergeAll(listOf(central, mawaqit, osm))

    fun mergeAll(sources: List<List<NearbyMosque>>): List<NearbyMosque> {
        val out = mutableListOf<NearbyMosque>()
        sources.forEach { list ->
            list.forEach { o ->
                val twin = out.indexOfFirst { sameMosque(it, o) }
                if (twin >= 0) {
                    val a = out[twin]
                    out[twin] = a.copy(
                        name = if (a.name == "Mosque") o.name else a.name,
                        address = a.address ?: o.address,
                        website = a.website ?: o.website
                    )
                } else out += o
            }
        }
        return out.sortedBy { it.distanceKm }
    }

    /**
     * What the list shows: every mosque within 5 miles. If there are none (countryside, travelling),
     * the closest ones further away so people always see where the nearest mosque is.
     */
    fun withinRadius(list: List<NearbyMosque>, radiusKm: Double = FIVE_MILES_KM, fallbackCount: Int = 15): List<NearbyMosque> {
        val sorted = list.sortedBy { it.distanceKm }
        val inside = sorted.filter { it.distanceKm <= radiusKm || it.source == "mine" }
        return if (inside.any { it.source != "mine" }) inside else (inside + sorted.filter { it !in inside }.take(fallbackCount)).sortedBy { it.distanceKm }
    }

    /** Photon (komoot) – free OpenStreetMap search engine; a second, independent way to reach OSM mosques. */
    fun parsePhoton(json: String, fromLat: Double, fromLon: Double): List<NearbyMosque> {
        val root = MiniJsonAccess.parse(json) as? Map<*, *> ?: return emptyList()
        val features = root["features"] as? List<*> ?: return emptyList()
        return features.mapNotNull { f ->
            val m = f as? Map<*, *> ?: return@mapNotNull null
            val coords = ((m["geometry"] as? Map<*, *>)?.get("coordinates") as? List<*>) ?: return@mapNotNull null
            val lon = num(coords.getOrNull(0)) ?: return@mapNotNull null
            val lat = num(coords.getOrNull(1)) ?: return@mapNotNull null
            val p = m["properties"] as? Map<*, *> ?: return@mapNotNull null
            fun t(k: String) = (p[k] as? String)?.takeIf { it.isNotBlank() }
            val value = t("osm_value")
            val name = t("name") ?: return@mapNotNull null
            val isMosque = value == "place_of_worship" || value == "mosque" ||
                Regex("(?i)masjid|mosque|islamic|musall|jami|مسجد|camii|mosquée|moschee|mezquita|moskee").containsMatchIn(name)
            if (!isMosque) return@mapNotNull null
            val address = listOfNotNull(
                listOfNotNull(t("housenumber"), t("street")).joinToString(" ").ifBlank { null },
                t("city") ?: t("district"), t("postcode")
            ).joinToString(", ").ifBlank { null }
            NearbyMosque(
                id = "osm_${(t("osm_type") ?: "N").lowercase()}_${p["osm_id"]}", name = name, latitude = lat, longitude = lon,
                address = address, distanceKm = Places.distanceKm(fromLat, fromLon, lat, lon), source = "osm"
            )
        }.sortedBy { it.distanceKm }
    }

    /** Google Places API (New) – searchNearby / searchText responses. */
    fun parseGooglePlaces(json: String, fromLat: Double, fromLon: Double): Pair<List<NearbyMosque>, String?> {
        val root = MiniJsonAccess.parse(json) as? Map<*, *> ?: return emptyList<NearbyMosque>() to null
        val places = root["places"] as? List<*> ?: emptyList<Any>()
        val list = places.mapNotNull { e ->
            val m = e as? Map<*, *> ?: return@mapNotNull null
            val loc = m["location"] as? Map<*, *> ?: return@mapNotNull null
            val lat = num(loc["latitude"]) ?: return@mapNotNull null
            val lon = num(loc["longitude"]) ?: return@mapNotNull null
            val name = ((m["displayName"] as? Map<*, *>)?.get("text") as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            NearbyMosque(
                id = "google_${m["id"] ?: "%.5f_%.5f".format(lat, lon)}", name = name, latitude = lat, longitude = lon,
                address = (m["formattedAddress"] as? String)?.takeIf { it.isNotBlank() },
                website = (m["websiteUri"] as? String)?.takeIf { it.isNotBlank() },
                distanceKm = Places.distanceKm(fromLat, fromLon, lat, lon), source = "google"
            )
        }
        return list.sortedBy { it.distanceKm } to (root["nextPageToken"] as? String)?.takeIf { it.isNotBlank() }
    }

    /**
     * The closest mosque whose own timetable is available in the app, within [maxKm].
     * Null when none is near – the screen then just lists the mosques found.
     */
    fun nearestWithTimetable(list: List<NearbyMosque>, maxKm: Double = 30.0): NearbyMosque? =
        list.sortedBy { it.distanceKm }.firstOrNull { it.publishesTimetable && it.distanceKm <= maxKm }

    /**
     * Overpass QL for every mosque around a point: tagged Muslim places of worship, mosque buildings,
     * and prayer places only named as a masjid/mosque (common in OSM when the religion tag is missing).
     */
    fun overpassQuery(lat: Double, lon: Double, radiusM: Int): String {
        val a = "(around:$radiusM,$lat,$lon)"
        return "[out:json][timeout:25];(" +
            "nwr[\"amenity\"=\"place_of_worship\"][\"religion\"=\"muslim\"]$a;" +
            "nwr[\"building\"=\"mosque\"]$a;" +
            "nwr[\"amenity\"=\"place_of_worship\"][\"name\"~\"masjid|mosque|musall|jami|islamic|مسجد|camii|mosquée|moschee|mezquita|moskee\",i]$a;" +
            ");out center tags 600;"
    }

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }
}
