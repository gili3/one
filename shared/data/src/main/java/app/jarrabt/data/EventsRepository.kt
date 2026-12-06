package app.jarrabt.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.TimeZone

/** Read side of events for the user app. Only `published` events are readable by users (rules). */
class EventsRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    /**
     * Published events of a city that are running or still to come at [nowMillis], soonest first (index: cityId + status + startsAt).
     * [zone] is the city's zone ([zoneForCity]): a start-only event lasts until the end of its day there.
     */
    suspend fun upcoming(cityId: String, nowMillis: Long = System.currentTimeMillis(), limit: Long = 10, zone: TimeZone = TimeZone.getDefault()): List<Event> =
        db.collection("events")
            .whereEqualTo("cityId", cityId)
            .whereEqualTo("status", EVENT_PUBLISHED)
            .whereGreaterThanOrEqualTo("startsAt", Timestamp(Date(nowMillis - ONGOING_LOOKBACK_MS)))
            .orderBy("startsAt", Query.Direction.ASCENDING)
            .limit(limit * EVENTS_FETCH_FACTOR)
            .get().await().documents.mapNotNull { it.toEvent() }
            .let { currentAndUpcoming(it, nowMillis, zone, limit.toInt()) }

    /** Published events at one place that are running or still to come at [nowMillis], soonest first (index: placeId + status + startsAt). [zone] as in [upcoming]. */
    suspend fun forPlace(placeId: String, nowMillis: Long = System.currentTimeMillis(), limit: Long = 20, zone: TimeZone = TimeZone.getDefault()): List<Event> =
        db.collection("events")
            .whereEqualTo("placeId", placeId)
            .whereEqualTo("status", EVENT_PUBLISHED)
            .whereGreaterThanOrEqualTo("startsAt", Timestamp(Date(nowMillis - ONGOING_LOOKBACK_MS)))
            .orderBy("startsAt", Query.Direction.ASCENDING)
            .limit(limit * EVENTS_FETCH_FACTOR)
            .get().await().documents.mapNotNull { it.toEvent() }
            .let { currentAndUpcoming(it, nowMillis, zone, limit.toInt()) }

    /** null when the event does not exist or is not visible to this user (draft, cancelled, deleted). */
    suspend fun event(id: String): Event? = try {
        db.collection("events").document(id).get().await().toEvent()
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
    }
}
