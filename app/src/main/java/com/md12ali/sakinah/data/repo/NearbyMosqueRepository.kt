package com.md12ali.sakinah.data.repo

import com.md12ali.sakinah.core.location.MosqueProfile
import com.md12ali.sakinah.core.location.NearbyMosque
import com.md12ali.sakinah.core.location.NearbyMosqueParsers
import com.md12ali.sakinah.core.location.Places
import com.md12ali.sakinah.core.location.TimetableSource
import com.md12ali.sakinah.core.location.UK_MOSQUE_OFFSETS
import com.md12ali.sakinah.core.prayer.CalculationMethod
import com.md12ali.sakinah.core.prayer.Offsets
import com.md12ali.sakinah.core.prayer.Prayer
import com.md12ali.sakinah.core.timetable.TimetableCsv
import com.md12ali.sakinah.data.local.TimetableDao
import com.md12ali.sakinah.data.local.TimetableDayEntity
import com.md12ali.sakinah.data.remote.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

/**
 * Finds mosques near any point on Earth:
 *  • Mawaqit (mawaqit.net) – mosques that publish their OWN timetable (begin + jamaat), 85+ countries
 *  • OpenStreetMap (Overpass API) – every mosque on the map, worldwide, free, no key
 *  • the app's curated UK central mosques (East London, Birmingham, Luton…)
 * Results are merged, de-duplicated and sorted by distance.
 */
/** Optional Google Places key, added at build time (GitHub secret PLACES_API_KEY). Empty = not used. */
object GooglePlaces {
    val key: String = com.md12ali.sakinah.BuildConfig.PLACES_API_KEY
    val enabled: Boolean get() = key.isNotBlank()
    const val FIELDS = "places.id,places.displayName,places.formattedAddress,places.location,places.websiteUri"
}

class NearbyMosqueRepository(
    private val dao: TimetableDao,
    private val geo: com.md12ali.sakinah.location.GeoHelper
) {

    private var cache: Triple<Double, Double, List<NearbyMosque>>? = null

    /**
     * Searches every directory at once and never hangs: each source has its own time limit, and
     * [onPartial] gets the merged list as soon as any source answers, so the screen fills in quickly.
     * Result: every mosque within 5 miles, nearest first (or the closest ones further away if none are that near).
     */
    suspend fun find(
        lat: Double, lon: Double, force: Boolean = false, saved: List<NearbyMosque> = emptyList(),
        onPartial: (List<NearbyMosque>) -> Unit = {}
    ): List<NearbyMosque> {
        cache?.let { (cLat, cLon, list) ->
            if (!force && Places.distanceKm(lat, lon, cLat, cLon) < 0.5 && list.isNotEmpty()) return list
        }
        val radiusM = (NearbyMosqueParsers.FIVE_MILES_KM * 1000).toInt()
        val mine = saved.map { it.copy(distanceKm = Places.distanceKm(lat, lon, it.latitude, it.longitude)) }
        val central = Places.mosques
            .map { NearbyMosque("central_${it.id}", it.name, it.latitude, it.longitude, it.address, it.website, null,
                distanceKm = Places.distanceKm(lat, lon, it.latitude, it.longitude), source = "uk-central") }
            .filter { it.distanceKm <= 30 }

        var mawaqit = emptyList<NearbyMosque>()
        var google = emptyList<NearbyMosque>()
        var geocoder = emptyList<NearbyMosque>()
        var osm = emptyList<NearbyMosque>()
        var photon = emptyList<NearbyMosque>()
        val lock = Any()
        // Priority when the same building appears twice: yours → UK central → Mawaqit (own timetable) → Google → OSM.
        fun merged(): List<NearbyMosque> = synchronized(lock) {
            NearbyMosqueParsers.withinRadius(
                NearbyMosqueParsers.mergeAll(listOf(mine, central, mawaqit.filter { it.distanceKm <= 60 }, google, geocoder, osm, photon))
            )
        }
        if (mine.isNotEmpty() || central.isNotEmpty()) onPartial(merged())

        coroutineScope {
            launch {
                within(12_000) { searchMawaqit(lat, lon) }?.let { r -> synchronized(lock) { mawaqit = r }; onPartial(merged()) }
            }
            if (GooglePlaces.enabled) launch {
                within(20_000) { searchGooglePlaces(lat, lon, radiusM) }?.takeIf { it.isNotEmpty() }
                    ?.let { r -> synchronized(lock) { google = r }; onPartial(merged()) }
            }
            launch {
                // Google's place data through the phone's own Geocoder (no key). Blocking on some phones – hard limit.
                within(20_000) { geo.searchMosquePois(lat, lon, NearbyMosqueParsers.FIVE_MILES_KM) }?.let { r ->
                    synchronized(lock) {
                        geocoder = r.map { (name, ll, addr) ->
                            NearbyMosque(
                                id = "google_${"%.5f".format(ll.first)}_${"%.5f".format(ll.second)}", name = name,
                                latitude = ll.first, longitude = ll.second, address = addr,
                                distanceKm = Places.distanceKm(lat, lon, ll.first, ll.second), source = "google"
                            )
                        }
                    }
                    onPartial(merged())
                }
            }
            launch {
                within(15_000) { searchPhoton(lat, lon) }?.takeIf { it.isNotEmpty() }
                    ?.let { r -> synchronized(lock) { photon = r }; onPartial(merged()) }
            }
            launch {
                // Every mosque on OpenStreetMap within 5 miles (the most complete free source worldwide).
                var r = within(40_000) { searchOsm(lat, lon, radiusM) }.orEmpty()
                if (r.isNotEmpty()) { synchronized(lock) { osm = r }; onPartial(merged()) }
                if (r.none { it.distanceKm <= NearbyMosqueParsers.FIVE_MILES_KM }) {
                    // Nothing within 5 miles (countryside / travelling) – look further so the nearest mosque is still shown.
                    r = within(40_000) { searchOsm(lat, lon, 50_000) }.orEmpty()
                    if (r.isNotEmpty()) { synchronized(lock) { osm = r }; onPartial(merged()) }
                }
            }
        }
        val result = merged()
        if (result.isNotEmpty()) cache = Triple(lat, lon, result)
        return result
    }

    /** Runs [block] off the main thread and gives up after [ms] even if the work inside is blocking. */
    private suspend fun <T> within(ms: Long, block: suspend () -> T): T? {
        val job = CoroutineScope(Dispatchers.IO + SupervisorJob()).async { runCatching { block() }.getOrNull() }
        return withTimeoutOrNull(ms) { job.await() } ?: run { job.cancel(); null }
    }

    private suspend fun searchMawaqit(lat: Double, lon: Double): List<NearbyMosque> =
        Http.get("https://mawaqit.net/api/2.0/mosque/search?lat=$lat&lon=$lon", 10_000)
            ?.let { NearbyMosqueParsers.parseMawaqitSearch(it, lat, lon) }.orEmpty()

    /**
     * Overpass servers are busy at times, so they're tried as a staggered race: the main server first,
     * a mirror joins every few seconds if no answer yet, and the first good answer wins.
     */
    private suspend fun searchOsm(lat: Double, lon: Double, radiusM: Int): List<NearbyMosque> {
        val q = NearbyMosqueParsers.overpassQuery(lat, lon, radiusM)
        val winner = kotlinx.coroutines.CompletableDeferred<List<NearbyMosque>>()
        // Detached scope: a slow server that's still downloading must not hold up the answer we already have.
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val jobs = OVERPASS_SERVERS.mapIndexed { i, server ->
            scope.launch {
                kotlinx.coroutines.delay(i * 4_000L)
                if (winner.isCompleted) return@launch
                val json = Http.postForm(server, "data", q, timeoutMs = 30_000) ?: return@launch
                if (!json.trimStart().startsWith("{")) return@launch          // "too busy" HTML page
                winner.complete(NearbyMosqueParsers.parseOverpass(json, lat, lon))
            }
        }
        scope.launch { jobs.forEach { it.join() }; winner.complete(emptyList()) }
        return try { winner.await() } finally { scope.coroutineContext[kotlinx.coroutines.Job]?.cancel() }
    }

    /** Photon (komoot): OpenStreetMap search, independent of Overpass. Two words, inside a 5-mile box. */
    private suspend fun searchPhoton(lat: Double, lon: Double): List<NearbyMosque> = coroutineScope {
        val km = NearbyMosqueParsers.FIVE_MILES_KM
        val dLat = km / 111.0
        val dLon = km / (111.0 * kotlin.math.cos(Math.toRadians(lat)).coerceAtLeast(0.2))
        val bbox = "${lon - dLon},${lat - dLat},${lon + dLon},${lat + dLat}"
        listOf("mosque", "masjid", "islamic centre").map { term ->
            async {
                Http.get("https://photon.komoot.io/api/?q=${java.net.URLEncoder.encode(term, "UTF-8")}" +
                    "&lat=$lat&lon=$lon&bbox=$bbox&limit=50&lang=en", 12_000)
                    ?.let { NearbyMosqueParsers.parsePhoton(it, lat, lon) }.orEmpty()
            }
        }.flatMap { it.await() }.distinctBy { it.id }
    }

    /**
     * Google Places (only when the app was built with a Places API key): the 20 closest mosques,
     * plus up to 60 more from a text search inside the same 5-mile area.
     */
    private suspend fun searchGooglePlaces(lat: Double, lon: Double, radiusM: Int): List<NearbyMosque> {
        val headers = geo.googleHeaders(GooglePlaces.key)
        val out = mutableListOf<NearbyMosque>()
        val nearbyBody = """{"includedTypes":["mosque"],"maxResultCount":20,"rankPreference":"DISTANCE",""" +
            """"locationRestriction":{"circle":{"center":{"latitude":$lat,"longitude":$lon},"radius":$radiusM}}}"""
        Http.postJson("https://places.googleapis.com/v1/places:searchNearby", nearbyBody,
            headers + ("X-Goog-FieldMask" to GooglePlaces.FIELDS), 10_000)
            ?.let { out += NearbyMosqueParsers.parseGooglePlaces(it, lat, lon).first }

        val km = radiusM / 1000.0
        val dLat = km / 111.0
        val dLon = km / (111.0 * kotlin.math.cos(Math.toRadians(lat)).coerceAtLeast(0.2))
        var token: String? = null
        for (page in 0 until 3) {
            val body = """{"textQuery":"mosque","pageSize":20,""" +
                (token?.let { "\"pageToken\":\"$it\"," } ?: "") +
                """"locationRestriction":{"rectangle":{"low":{"latitude":${lat - dLat},"longitude":${lon - dLon}},""" +
                """"high":{"latitude":${lat + dLat},"longitude":${lon + dLon}}}}}"""
            val json = Http.postJson("https://places.googleapis.com/v1/places:searchText", body,
                headers + ("X-Goog-FieldMask" to GooglePlaces.FIELDS + ",nextPageToken"), 10_000) ?: break
            val (list, next) = NearbyMosqueParsers.parseGooglePlaces(json, lat, lon)
            out += list
            token = next ?: break
        }
        return out.distinctBy { it.id }
    }

    /**
     * A mosque shared from Google Maps (Share → Copy link, or Share → Azan).
     * Follows maps.app.goo.gl short links, reads the exact pin and name.
     */
    suspend fun fromGoogleMapsText(text: String): NearbyMosque? {
        val url = com.md12ali.sakinah.core.location.GoogleMapsLink.firstUrl(text) ?: return null
        val chain = if (com.md12ali.sakinah.core.location.GoogleMapsLink.isGoogleMaps(url)) Http.redirectChain(url) else listOf(url)
        val place = chain.reversed().firstNotNullOfOrNull { com.md12ali.sakinah.core.location.GoogleMapsLink.parse(it) } ?: return null
        val name = place.name ?: com.md12ali.sakinah.core.location.GoogleMapsLink.nameFromSharedText(text) ?: "My mosque"
        return NearbyMosque(
            id = "mine_${"%.5f".format(place.latitude)}_${"%.5f".format(place.longitude)}",
            name = name, latitude = place.latitude, longitude = place.longitude, source = "mine"
        )
    }

    /** Turns a found mosque into a profile the prayer-time engine can follow. */
    fun toProfile(m: NearbyMosque, countryCode: String?): MosqueProfile {
        Places.mosqueById(m.id.removePrefix("central_"))?.let { return it }
        return MosqueProfile(
            id = m.id,
            city = m.address ?: "",
            name = m.name,
            address = m.address ?: "",
            latitude = m.latitude,
            longitude = m.longitude,
            sources = listOfNotNull(
                m.mawaqitSlug?.let { TimetableSource.Mawaqit(it) },
                m.website?.let { TimetableSource.DiscoverFromWebsite(it) }
            ),
            method = CalculationMethod.forCountry(countryCode),
            madhab = CalculationMethod.defaultMadhabFor(countryCode),
            fallbackOffsets = if (countryCode.equals("GB", true)) UK_MOSQUE_OFFSETS else Offsets(),
            website = m.website,
            coordinatesApproximate = false
        )
    }

    /** If the full Mawaqit calendar can't be read, keep today's times from the search result. */
    suspend fun saveTodayFromSearch(m: NearbyMosque, date: LocalDate = LocalDate.now()) {
        val t = m.todayTimes
        val order = when (t.size) {
            5 -> listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
            6 -> listOf(Prayer.FAJR, Prayer.SUNRISE, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
            else -> return
        }
        val map = order.zip(t).mapNotNull { (p, v) -> TimetableCsv.parseTime(v, p)?.let { p to it.toString() } }.toMap()
        if (map.size != order.size) return
        dao.upsert(listOf(TimetableDayEntity(
            mosqueId = m.id, date = date.toString(),
            fajr = map.getValue(Prayer.FAJR), sunrise = map[Prayer.SUNRISE], dhuhr = map.getValue(Prayer.DHUHR),
            asr = map.getValue(Prayer.ASR), maghrib = map.getValue(Prayer.MAGHRIB), isha = map.getValue(Prayer.ISHA),
            fajrJ = null, dhuhrJ = null, asrJ = null, maghribJ = null, ishaJ = null,
            source = "mawaqit:${m.mawaqitSlug}", fetchedAt = System.currentTimeMillis()
        )))
    }

    companion object {
        val OVERPASS_SERVERS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
        )
    }
}
