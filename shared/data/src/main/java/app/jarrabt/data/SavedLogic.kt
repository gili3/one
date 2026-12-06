package app.jarrabt.data

import java.util.TimeZone

/** Limits mirrored by `firestore.rules` (groups) — the data is private to the user, so the caps are mostly a UX guard. */
const val MAX_GROUPS = 20
const val MAX_GROUP_NAME = 40
const val MAX_PLACE_GROUPS = 20

/** A place the user saved (`users/{uid}/savedPlaces/{placeId}`); [groupIds] are the user's own collections it belongs to. */
data class SavedPlaceRef(val placeId: String, val savedAtMillis: Long, val groupIds: List<String> = emptyList())

/** A page of [SavedPlaceRef]s; [cursor] is the last document (null when the page is empty) and [endReached] says no further page exists. */
data class SavedRefsPage(val refs: List<SavedPlaceRef>, val cursor: com.google.firebase.firestore.DocumentSnapshot?, val endReached: Boolean)

/** [existing] followed by the refs of [more] it does not already hold (a place saved meanwhile can shift between pages). */
fun mergeSavedRefs(existing: List<SavedPlaceRef>, more: List<SavedPlaceRef>): List<SavedPlaceRef> {
    val have = existing.mapTo(HashSet()) { it.placeId }
    return existing + more.filter { have.add(it.placeId) }
}

/** A private collection of saved places (`users/{uid}/groups/{id}`), design page 6 «مجموعات». */
data class PlaceGroup(val id: String, val name: String, val createdAtMillis: Long)

/** An event the user saved (`users/{uid}/savedEvents/{eventId}`). */
data class SavedEventRef(val eventId: String, val savedAtMillis: Long)

/** A group as the grid shows it: name, how many (still available) places, and an image from its newest place that has one. */
data class GroupCard(val group: PlaceGroup, val placeCount: Int, val coverUrl: String)

enum class SavedSort { RECENT, NEAREST }

enum class GroupNameIssue { EMPTY, TOO_LONG, DUPLICATE, LIMIT }

/**
 * Why [name] cannot be used for a group, or null. Names are compared after Arabic normalisation, so «مفضّلة» and «مفضلة» clash.
 * [ignoreId] is the group being renamed (it may keep its own name and is exempt from the group cap).
 */
fun groupNameIssue(name: String, existing: List<PlaceGroup>, ignoreId: String? = null): GroupNameIssue? {
    val t = name.trim()
    if (t.isEmpty()) return GroupNameIssue.EMPTY
    if (t.length > MAX_GROUP_NAME) return GroupNameIssue.TOO_LONG
    val key = normalizeArabic(t)
    if (existing.any { it.id != ignoreId && normalizeArabic(it.name) == key }) return GroupNameIssue.DUPLICATE
    if (ignoreId == null && existing.size >= MAX_GROUPS) return GroupNameIssue.LIMIT
    return null
}

private fun Place.cardImage(): String = coverUrl.ifBlank { photos.firstOrNull().orEmpty() }.ifBlank { logoUrl }

/**
 * Saved places as result rows, newest saved first ([SavedSort.RECENT]) or nearest first ([SavedSort.NEAREST], places without
 * coordinates last). [groupId] limits the list to one group. References whose place is gone (archived/deleted) are skipped.
 */
fun savedHits(
    refs: List<SavedPlaceRef>,
    places: Map<String, Place>,
    categoryNames: Map<String, String>,
    groupId: String?,
    sort: SavedSort,
    origin: Pair<Double, Double>?,
    nowMillis: Long,
    /** The zone of a place's city ([zoneForCity]): saved places can belong to different cities, so "open now" is judged per place (T30). */
    zoneOf: (Place) -> TimeZone,
): List<SearchHit> {
    val hits = refs.asSequence()
        .filter { groupId == null || groupId in it.groupIds }
        .mapNotNull { ref -> places[ref.placeId] }
        .map { p ->
            val status = p.openingHours()?.statusAt(nowMillis, zoneOf(p)) ?: OpenStatus.Unknown
            val distance = if (origin != null && p.hasCoordinates()) Geohash.distanceMeters(origin.first, origin.second, p.lat, p.lng) else null
            SearchHit(p, categoryNames[p.categoryId].orEmpty(), distance, status)
        }
        .toList()
    if (sort == SavedSort.RECENT) return hits
    return hits.sortedWith(Comparator<SearchHit> { a, b ->
        val da = a.distanceM
        val db = b.distanceM
        when {
            da != null && db != null -> da.compareTo(db)
            da != null -> -1
            db != null -> 1
            else -> 0
        }
    })
}

/** One card per group (in the given order) with the number of its places that are still available. */
fun groupCards(groups: List<PlaceGroup>, refs: List<SavedPlaceRef>, places: Map<String, Place>): List<GroupCard> =
    groups.map { g ->
        val members = refs.filter { g.id in it.groupIds }.mapNotNull { places[it.placeId] }
        GroupCard(g, members.size, members.firstNotNullOfOrNull { it.cardImage().ifBlank { null } }.orEmpty())
    }

/** An event is over once its end (or, with no end, its start) has passed. */
fun Event.isOver(nowMillis: Long): Boolean = (endsAtMillis ?: startsAtMillis) < nowMillis

/** Saved events: upcoming ones soonest first, then finished ones, most recent first. */
fun orderSavedEvents(events: List<Event>, nowMillis: Long): List<Event> {
    val (past, upcoming) = events.partition { it.isOver(nowMillis) }
    return upcoming.sortedBy { it.startsAtMillis } + past.sortedByDescending { it.startsAtMillis }
}

/** Saved places looked up one by one: [found] are readable and active; [failedIds] could not be read at all (network, timeout). A deleted or archived place is neither. */
data class PlaceLookup(val found: Map<String, Place>, val failedIds: Set<String>)

/** [places] to show, and whether some place could not be read now and has no earlier copy to fall back on (U-06). */
data class SavedPlacesResolved(val places: Map<String, Place>, val incomplete: Boolean)

/**
 * A failed lookup is not a removal: a place that could not be read keeps the copy shown before, so a weak connection does not make
 * saved places «disappear». Only a place with no earlier copy makes the result [SavedPlacesResolved.incomplete] (the screen then offers a retry).
 */
fun resolveSavedPlaces(lookup: PlaceLookup, previous: Map<String, Place>): SavedPlacesResolved {
    val kept = lookup.failedIds.mapNotNull { id -> previous[id]?.let { id to it } }.toMap()
    return SavedPlacesResolved(lookup.found + kept, incomplete = lookup.failedIds.any { it !in kept })
}
