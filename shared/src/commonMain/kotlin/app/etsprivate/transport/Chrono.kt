package app.etsprivate.transport

import app.etsprivate.json.JSONArray
import app.etsprivate.json.JSONObject
import app.etsprivate.platform.Prefs
import app.etsprivate.platform.debugLog
import app.etsprivate.platform.httpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val BASE = "https://svcchronomobile.artm.quebec"

data class Place(val name: String, val lieuId: String?, val lat: Double?, val lng: Double?, val isTransitStop: Boolean = false)

data class LatLng(val lat: Double, val lng: Double)

data class Milestone(
    val summary: String,
    val isTransit: Boolean,
    val mode: String?,
    val routeShortName: String?,

    val title: String?,

    val vehicleType: String?,
    val color: String?,
    val directionTransit: String?,
    val departureStop: String?,
    val arrivalStop: String?,

    val departureTime: Long,
    val arrivalTime: Long,
    val durationSeconds: Double,
    val distanceMeters: Double,

    val polyline: String?,
    val departPoint: LatLng?,
    val arrivePoint: LatLng?,
    val agencyCode: String?,
    val stopCount: Int?,
)

data class Itinerary(
    val departureTime: Long,
    val arrivalTime: Long,
    val durationText: String?,
    val milestones: List<Milestone>,
)

private fun JSONObject.point(latKey: String, lngKey: String): LatLng? {
    val lat = optDouble(latKey, Double.NaN)
    val lng = optDouble(lngKey, Double.NaN)
    return if (lat.isNaN() || lng.isNaN()) null else LatLng(lat, lng)
}

private fun JSONObject.optText(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key, "").ifBlank { null }

object Chrono {
    var language: String = "fr"

    private var accessToken: String? = null
    private val signIn = Mutex()
    private val prefs get() = Prefs("chrono_client")

    private suspend fun ensureAuthenticated() = signIn.withLock {
        if (accessToken != null) return@withLock
        runCatching { prefs.getString("refreshToken", null) }.getOrNull()?.let { stored ->
            val (status, body) = post("/ws/profils/token", """{"refreshToken":"$stored"}""", authed = false)
            if (status == 200) {
                storeTokens(JSONObject(body).getJSONObject("reponse"))
                return@withLock
            }
        }
        val (s1, b1) = post(
            "/ws/profils",
            """{"organisation":"RTM","langue":"$language","abonnementCourrielARTM":false,"abonnementCourrielRTL":false,"abonnementCourrielRTM":false,"abonnementCourrielSTL":false,"version":"1"}""",
            authed = false,
        )
        check(s1 == 201) { "signup failed: $s1" }
        val anonymous = JSONObject(b1).getJSONObject("reponse").getString("jetonAnonyme")
        val login = httpClient.post(BASE + "/ws/profils/authentifier") {
            header("Content-Type", "application/json; charset=utf-8")
            header("Accept", "application/json")
            setBody("""{"jetonAnonyme":"$anonymous"}""")
        }
        check(login.status.value == 200) { "login failed: ${login.status.value}" }
        val session = login.headers.getAll("Set-Cookie").orEmpty()
            .flatMap { it.split(',') }
            .map { it.trim() }
            .firstOrNull { it.startsWith("ss-id=") }
            ?.substringAfter("ss-id=")?.substringBefore(";")
        val token = httpClient.get(BASE + "/ws/profils/token") {
            header("Accept", "application/json")
            if (session != null) header("Cookie", "ss-id=$session")
        }
        check(token.status.value == 200) { "token fetch failed: ${token.status.value}" }
        storeTokens(JSONObject(token.text()).getJSONObject("reponse"))
    }

    private fun storeTokens(reponse: JSONObject) {
        accessToken = reponse.getString("accessToken")

        val refresh = reponse.getString("refreshToken")
        runCatching { prefs.putString("refreshToken", refresh) }
    }

    private suspend fun get(path: String): Pair<Int, String> {
        ensureAuthenticated()
        var response = request(path)
        if (response.status.value == 401) {
            accessToken = null
            ensureAuthenticated()
            response = request(path)
        }
        val body = response.text()
        debugLog("Chrono", "GET ${path.substringBefore('?')} -> ${response.status.value}")
        return response.status.value to body
    }

    private suspend fun request(path: String): HttpResponse = httpClient.get(BASE + path) {
        header("Accept", "application/json")
        header("Authorization", "Bearer $accessToken")
    }

    private suspend fun post(path: String, json: String, authed: Boolean): Pair<Int, String> {
        val response = httpClient.post(BASE + path) {
            header("Content-Type", "application/json; charset=utf-8")
            header("Accept", "application/json")
            if (authed) header("Authorization", "Bearer $accessToken")
            setBody(json)
        }
        return response.status.value to response.text()
    }

    suspend fun suggestPlaces(term: String): List<Place> {
        if (term.isBlank()) return emptyList()
        val (status, body) = get("/ws/planificateur/lieux/suggestions?TermeRecherche=${term.encodeURLParameter()}&Langue=$language")
        if (status != 200) return emptyList()
        val array = JSONObject(body).optJSONArray("reponse") ?: JSONArray()
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Place(o.getString("nom"), o.optText("lieuId"), null, null, o.optBoolean("estTransit", false))
        }
    }

    suspend fun itineraries(origin: Place, destination: Place, departAt: Long? = null, arriveBy: Long? = null): List<Itinerary> {
        val params = StringBuilder("/ws/planificateur/trajets?")
        fun addPlace(prefix: String, p: Place) {
            if (p.lieuId != null) {
                params.append("${prefix}LieuId=${p.lieuId.encodeURLParameter()}&")
            } else if (p.lat != null && p.lng != null) {
                params.append("${prefix}Latitude=${p.lat}&${prefix}Longitude=${p.lng}&")
            }
        }
        addPlace("Origine", origin)
        addPlace("Destination", destination)
        when {
            arriveBy != null -> params.append("HeureArriveeUTC=$arriveBy&")
            departAt != null -> params.append("HeureDepartUTC=$departAt&")
        }
        params.append("UtiliserMetro=true&UtiliserBus=true&UtiliserTrain=true&UtiliserVelo=false&Langue=$language")
        val (status, body) = get(params.toString())
        check(status == 200) { "itinerary request failed: $status" }
        return parseItineraries(body)
    }

    suspend fun nextDepartures(leg: Milestone, limit: Int = 3): List<Long> {
        val from = leg.departPoint ?: return emptyList()
        val to = leg.arrivePoint ?: return emptyList()
        val route = leg.routeShortName?.trim().orEmpty()
        val found = runCatching {
            itineraries(
                Place(leg.departureStop.orEmpty(), null, from.lat, from.lng),
                Place(leg.arrivalStop.orEmpty(), null, to.lat, to.lng),
                departAt = app.etsprivate.time.nowMillis() / 1000,
            )
        }.getOrNull().orEmpty()
        return found.flatMap { it.milestones }
            .filter { it.isTransit && it.departureTime > 0 }
            .filter { route.isEmpty() || it.routeShortName?.trim() == route }
            .map { it.departureTime }
            .distinct()
            .sorted()
            .take(limit)
    }
}

internal fun parseItineraries(body: String): List<Itinerary> {
    val reponse = JSONObject(body).getJSONObject("reponse")
    check(reponse.getString("statut") == "OK") { "planner status: ${reponse.getString("statut")}" }
    val array = reponse.optJSONArray("itineraires") ?: JSONArray()
    return (0 until array.length()).map { i ->
        val it = array.getJSONObject(i)
        val legs = it.optJSONArray("jalons") ?: JSONArray()
        Itinerary(
            departureTime = it.optLong("heureDepart", 0),
            arrivalTime = it.optLong("heureArrivee", 0),
            durationText = it.optText("dureeTexte"),
            milestones = (0 until legs.length()).map { j ->
                val m = legs.getJSONObject(j)
                Milestone(
                    summary = m.optString("sommaire", ""),
                    isTransit = m.optBoolean("estTransit", false),
                    mode = m.optText("mode"),
                    routeShortName = m.optText("routeNomCourt"),
                    title = m.optText("titre"),
                    vehicleType = m.optText("typeVehicule"),
                    color = m.optText("couleur"),
                    directionTransit = m.optText("directionTransit"),
                    departureStop = m.optText("arretDepart"),
                    arrivalStop = m.optText("arretArrivee"),
                    departureTime = m.optLong("heureDepart", 0),
                    arrivalTime = m.optLong("heureArrivee", 0),
                    durationSeconds = m.optDouble("dureeSecondes", 0.0),
                    distanceMeters = m.optDouble("distanceMetres", 0.0),
                    polyline = m.optText("pointsPolyligne"),
                    departPoint = m.point("departLatitude", "departLongitude"),
                    arrivePoint = m.point("arriveeLatitude", "arriveeLongitude"),
                    agencyCode = m.optText("agenceCode"),
                    stopCount = m.optInt("nbArrets", 0).takeIf { n -> n > 0 },
                )
            },
        )
    }
}

private suspend fun HttpResponse.text(): String = decodeBody(readRawBytes())

internal fun decodeBody(bytes: ByteArray): String {
    val utf8 = bytes.decodeToString()
    val decoded = if (utf8.contains('�')) latin1(bytes) else utf8
    return repairMojibake(decoded)
}

private fun latin1(bytes: ByteArray): String = buildString(bytes.size) { bytes.forEach { append((it.toInt() and 0xFF).toChar()) } }

internal fun repairMojibake(text: String): String {
    if (!text.contains('Ã') && !text.contains('Â')) return text
    if (text.any { it.code > 0xFF }) return text
    val repaired = ByteArray(text.length) { text[it].code.toByte() }.decodeToString()
    if (repaired.contains('�')) return text
    val before = text.count { it == 'Ã' || it == 'Â' }
    val after = repaired.count { it == 'Ã' || it == 'Â' }
    return if (after < before) repaired else text
}

fun decodePolyline(encoded: String): List<LatLng> {
    val points = mutableListOf<LatLng>()
    var index = 0
    var lat = 0
    var lng = 0
    while (index < encoded.length) {
        fun nextValue(): Int {
            var result = 0
            var shift = 0
            var byte: Int
            do {
                byte = encoded[index++].code - 63
                result = result or ((byte and 0x1f) shl shift)
                shift += 5
            } while (byte >= 0x20 && index < encoded.length)
            return if (result and 1 != 0) (result shr 1).inv() else result shr 1
        }
        lat += nextValue()
        if (index >= encoded.length && points.isEmpty()) break
        lng += nextValue()
        points.add(LatLng(lat / 1e5, lng / 1e5))
    }
    return points
}
