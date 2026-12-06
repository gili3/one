package app.jarrabt.data

import java.security.MessageDigest

// T25 (app side): what an incoming push means and what the user's switches allow, as pure functions (unit-tested, no Android classes).
// The server (firebase/functions/src/notifyLogic.ts) sends data-only messages; the app builds the visible text from its own string resources.

/** The three switches of the user's notification settings, saved at `users/{uid}/prefs/notifications`. Missing settings mean everything is on. */
data class NotificationPrefs(val experiences: Boolean = true, val comments: Boolean = true, val events: Boolean = true) {
    /** The document fields the rules accept (`updatedAt` is added by the repository). */
    fun toFields(): Map<String, Boolean> = mapOf("experiences" to experiences, "comments" to comments, "events" to events)

    fun withCategory(category: NoticeCategory, on: Boolean): NotificationPrefs = when (category) {
        NoticeCategory.EXPERIENCES -> copy(experiences = on)
        NoticeCategory.COMMENTS -> copy(comments = on)
        NoticeCategory.EVENTS -> copy(events = on)
    }

    fun allows(category: NoticeCategory): Boolean = when (category) {
        NoticeCategory.EXPERIENCES -> experiences
        NoticeCategory.COMMENTS -> comments
        NoticeCategory.EVENTS -> events
    }

    companion object {
        /** Only an explicit `false` switches a category off (same rule as `wantsNotice` on the server). */
        fun fromFields(fields: Map<String, Any?>?): NotificationPrefs = NotificationPrefs(
            experiences = fields?.get("experiences") != false,
            comments = fields?.get("comments") != false,
            events = fields?.get("events") != false,
        )
    }
}

enum class NoticeCategory { EXPERIENCES, COMMENTS, EVENTS }

enum class NoticeType(val wire: String, val category: NoticeCategory) {
    EXPERIENCE_APPROVED("experience_approved", NoticeCategory.EXPERIENCES),
    EXPERIENCE_REJECTED("experience_rejected", NoticeCategory.EXPERIENCES),
    COMMENT_NEW("comment_new", NoticeCategory.COMMENTS),
    EVENT_NEW("event_new", NoticeCategory.EVENTS),
    EVENT_REMINDER("event_reminder", NoticeCategory.EVENTS), // T28-3: an event I saved or marked interest in starts soon
}

/** A push the app may show. [placeName], [userName] and [eventTitle] come from the message and may be blank (the text then simply has no name in it). */
data class IncomingNotice(val type: NoticeType, val target: ShareTarget, val placeName: String, val userName: String, val eventTitle: String)

/** FCM topic of the events of one city; the same name the server publishes to (`eventsTopic` in notifyLogic.ts). Null for a city id that cannot be a topic. */
const val EVENTS_TOPIC_PREFIX = "events_"
private val TOPIC_PART_RE = Regex("^[A-Za-z0-9_-]{1,100}$")
fun eventsTopic(cityId: String): String? = if (TOPIC_PART_RE.matches(cityId)) EVENTS_TOPIC_PREFIX + cityId else null

private val ID_RE = Regex("^[A-Za-z0-9_-]{1,128}$")

/**
 * Reads the data of a received push. Null (show nothing) when:
 * - the type is unknown or a field needed to open the place/event is missing or not a valid document id;
 * - it is addressed to another account (`uid` present and different from [currentUid]) or nobody is signed in;
 * - the user's own settings switch that category off.
 * Every notice, whatever its type, opens the place (experience and comment notices) or the event it is about.
 */
fun parseNotice(data: Map<String, String>, currentUid: String?, prefs: NotificationPrefs): IncomingNotice? {
    if (currentUid.isNullOrBlank()) return null
    val type = NoticeType.entries.firstOrNull { it.wire == data["type"] } ?: return null
    if (!prefs.allows(type.category)) return null
    val to = data["uid"]
    if (type != NoticeType.EVENT_NEW && to != currentUid) return null // direct notices always name their recipient
    if (to != null && to != currentUid) return null
    val target = when (type) {
        NoticeType.EVENT_NEW, NoticeType.EVENT_REMINDER -> data["eventId"]?.takeIf { ID_RE.matches(it) }?.let { ShareTarget(ShareKind.EVENT, it) }
        else -> data["placeId"]?.takeIf { ID_RE.matches(it) }?.let { ShareTarget(ShareKind.PLACE, it) }
    } ?: return null
    return IncomingNotice(type, target, data["placeName"].orEmpty().trim(), data["userName"].orEmpty().trim(), data["title"].orEmpty().trim())
}

/** `jarrabt://place/<id>` or `jarrabt://event/<id>`: the link a tapped notification opens (the same path as a shared link, T24). */
fun IncomingNotice.link(): String? = appLink(target.kind, target.id)

/** Id of a device document: the SHA-256 hex of the FCM token (the rules require exactly 64 lower-case hex characters). */
fun deviceDocId(token: String): String =
    MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** The rules accept tokens of 20..4096 characters. */
fun isRegistrableToken(token: String): Boolean = token.length in 20..4096

/** Topics to join and to leave so the device follows the events of every city while the events switch is on, and none when it is off. */
data class TopicChanges(val subscribe: Set<String>, val unsubscribe: Set<String>)

fun topicChanges(cityIds: Collection<String>, eventsOn: Boolean, joined: Set<String>): TopicChanges {
    val wanted = if (eventsOn) cityIds.mapNotNull(::eventsTopic).toSet() else emptySet()
    return TopicChanges(subscribe = wanted - joined, unsubscribe = joined - wanted)
}
