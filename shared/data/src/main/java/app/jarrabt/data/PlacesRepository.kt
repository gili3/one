package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

const val PAGE_SIZE = 20L

/** Cities and categories change rarely; city places feed Search and Map, which used to read them separately (U-05). */
private val taxaCache = TtlCache<String, List<Taxon>>(ttlMs = 10 * 60_000L)
private val nearbyCache = TtlCache<String, List<Place>>(ttlMs = 2 * 60_000L)
private val mapCache = TtlCache<String, List<Place>>(ttlMs = 3 * 60_000L)

class PlacesRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    private suspend fun taxa(collection: String): List<Taxon> {
        taxaCache.get(collection)?.let { return it }
        val loaded = db.collection(collection).get().await().documents
            .mapNotNull { it.toTaxon() }
            .filter { it.active }
            .sortedWith(compareBy({ it.order }, { it.name }))
        taxaCache.put(collection, loaded)
        return loaded
    }

    suspend fun categories(): List<Taxon> = taxa("categories")
    suspend fun cities(): List<Taxon> = taxa("cities")

    /** Drops cached cities, categories and city places (pull-to-refresh / retry buttons). */
    fun invalidateCache() { taxaCache.clear(); mapCache.clear(); nearbyCache.clear() }

    /** A city is always required (matches the composite indexes). */
    suspend fun page(
        cityId: String,
        categoryId: String?,
        sort: PlaceSort,
        cursor: DocumentSnapshot?,
    ): PlacePage {
        var q: Query = db.collection("places")
            .whereEqualTo("status", "active")
            .whereEqualTo("cityId", cityId)
        if (categoryId != null) q = q.whereEqualTo("categoryId", categoryId)
        q = when (sort) {
            PlaceSort.TOP -> q.orderBy("ratingAvg", Query.Direction.DESCENDING)
            PlaceSort.NEWEST -> q.orderBy("createdAt", Query.Direction.DESCENDING)
        }
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(PAGE_SIZE).get().await()
        return PlacePage(
            places = snap.documents.mapNotNull { it.toPlace() },
            cursor = snap.documents.lastOrNull(),
            endReached = snap.size() < PAGE_SIZE,
        )
    }

    /**
     * edit.md §2.2: rated places of a city, best first. Reads the [limit] best averages (index status+cityId+ratingAvg) and ranks them
     * with [rankTopRated] (Bayesian, unrated places dropped), so the order is the one the home strip shows.
     */
    suspend fun topRated(cityId: String, limit: Long = HOME_LIST_CAP): List<Place> =
        rankTopRated(
            db.collection("places").whereEqualTo("status", "active").whereEqualTo("cityId", cityId)
                .orderBy("ratingAvg", Query.Direction.DESCENDING).limit(limit)
                .get().await().documents.mapNotNull { it.toPlace() },
        )

    /**
     * edit.md §2.3: places that have no ratings yet, newest first. Reads the [limit] newest places (index status+cityId+createdAt) and
     * keeps the unrated ones, so a rated place never shows here and the order is simply the date added.
     */
    suspend fun newPlaces(cityId: String, limit: Long = HOME_LIST_CAP): List<Place> =
        selectNewPlaces(
            db.collection("places").whereEqualTo("status", "active").whereEqualTo("cityId", cityId)
                .orderBy("createdAt", Query.Direction.DESCENDING).limit(limit)
                .get().await().documents.mapNotNull { it.toPlace() },
        )

    /** All active places of a city for the map (capped; markers are clustered client-side). */
    suspend fun mapPlaces(cityId: String, categoryId: String?, limit: Long = 300): List<Place> {
        val key = "$cityId|${categoryId.orEmpty()}|$limit"
        mapCache.get(key)?.let { return it }
        val loaded = loadMapPlaces(cityId, categoryId, limit)
        mapCache.put(key, loaded)
        return loaded
    }

    private suspend fun loadMapPlaces(cityId: String, categoryId: String?, limit: Long): List<Place> {
        var q: Query = db.collection("places")
            .whereEqualTo("status", "active")
            .whereEqualTo("cityId", cityId)
        if (categoryId != null) q = q.whereEqualTo("categoryId", categoryId)
        return q.orderBy("ratingAvg", Query.Direction.DESCENDING).limit(limit)
            .get().await().documents.mapNotNull { it.toPlace() }
    }

    /** Places within [radiusM] of a point, using geohash cells (index: status + geohash) then an exact distance filter. */
    suspend fun nearby(lat: Double, lng: Double, radiusM: Double): List<Place> {
        val key = "${"%.3f".format(java.util.Locale.US, lat)}|${"%.3f".format(java.util.Locale.US, lng)}|${radiusM.toLong()}"
        nearbyCache.get(key)?.let { return it }
        val cells = Geohash.coverCells(lat, lng, radiusM)
        val all = coroutineScope {
            cells.map { cell ->
                async {
                    db.collection("places")
                        .whereEqualTo("status", "active")
                        .orderBy("geohash")
                        .startAt(cell).endAt(cell + "\uf8ff")
                        .limit(100)
                        .get().await().documents.mapNotNull { it.toPlace() }
                }
            }.awaitAll()
        }
        val result = all.flatten().distinctBy { it.id }
            .filter { Geohash.distanceMeters(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedBy { Geohash.distanceMeters(lat, lng, it.lat, it.lng) }
        nearbyCache.put(key, result)
        return result
    }

    suspend fun place(id: String): Place? = db.collection("places").document(id).get().await().toPlace()

    suspend fun isSaved(uid: String, placeId: String): Boolean =
        db.collection("users").document(uid).collection("savedPlaces").document(placeId).get().await().exists()

    suspend fun setSaved(uid: String, placeId: String, saved: Boolean) {
        val ref = db.collection("users").document(uid).collection("savedPlaces").document(placeId)
        // Already saved (e.g. from another device): done. A second `set` would count as an update, which the rules refuse (U-06).
        if (saved) { if (!ref.get().await().exists()) ref.set(mapOf("placeId" to placeId, "createdAt" to FieldValue.serverTimestamp())).await() }
        else ref.delete().await()
    }
}
