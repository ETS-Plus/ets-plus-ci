package app.etsprivate.transport

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertTrue

class ChronoLiveTest {
    @Test fun plansFromBerriToTheSchool(): Unit = runBlocking {
        assumeTrue(System.getProperty("chrono.live") == "true")
        val places = Chrono.suggestPlaces("Berri-UQAM")
        println("places: ${places.take(3)}")
        assertTrue(places.isNotEmpty())
        val school = Place("ETS, Pavillon A", "ChIJU4_0wfIbyUwRz0kGq6rQtxs", null, null)
        val trips = Chrono.itineraries(places.first(), school)
        trips.take(2).forEach { trip ->
            println("${trip.durationText}: " + trip.milestones.joinToString(" > ") { "${it.routeShortName ?: "walk"}(${it.vehicleType}, ${it.color}, ${it.polyline?.length})" })
        }
        assertTrue(trips.isNotEmpty())
        assertTrue(trips.first().milestones.any { it.polyline?.let(::decodePolyline)?.isNotEmpty() == true })

        trips.flatMap { it.milestones }.firstOrNull { it.isTransit }?.let { ride ->
            println("next departures of ${ride.routeShortName}: ${Chrono.nextDepartures(ride)}")
        }
    }
}
