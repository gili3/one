package app.jarrabt.data

import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

private const val PROFILE_RECENT_LIMIT = 30L

/**
 * Read-only numbers and photos for the profile page. The rules let a user list their own experiences
 * (`userId == uid`, any status) and their own `savedPlaces`; counts use Firestore aggregation (one cheap read per 1000 docs).
 */
class ProfileRepository(
    private val db: FirebaseFirestore, private val storage: FirebaseStorage,
    private val ratings: RatingsRepository = RatingsRepository(db),
) {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseStorage.getInstance())

    private fun mine(uid: String) = db.collection("experiences").whereEqualTo("userId", uid)

    suspend fun stats(uid: String): ProfileStats = coroutineScope {
        val all = async { mine(uid).count().get(AggregateSource.SERVER).await().count }
        val published = async { mine(uid).whereEqualTo("status", "approved").count().get(AggregateSource.SERVER).await().count }
        val saved = async { db.collection("users").document(uid).collection("savedPlaces").count().get(AggregateSource.SERVER).await().count }
        val rated = async { ratings.count(uid) }
        ProfileStats(all.await().toInt(), published.await().toInt(), saved.await().toInt(), rated.await())
    }

    /** The user's latest experiences (any status), newest first. Index: userId + createdAt↓. */
    suspend fun recentExperiences(uid: String): List<Experience> =
        mine(uid).orderBy("createdAt", Query.Direction.DESCENDING).limit(PROFILE_RECENT_LIMIT)
            .get().await().documents.mapNotNull { it.toExperience() }

    /**
     * «تجاربي»: the user's own experiences of any status, newest first, one page at a time (same index: userId + createdAt↓).
     * The rules allow listing one's own documents, so pending, rejected and hidden ones come back too.
     */
    suspend fun myExperiencesPage(uid: String, cursor: DocumentSnapshot?): ExperiencePage {
        var q: Query = mine(uid).orderBy("createdAt", Query.Direction.DESCENDING)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(PAGE_SIZE).get().await()
        return ExperiencePage(snap.documents.mapNotNull { it.toExperience() }, snap.documents.lastOrNull(), snap.size() < PAGE_SIZE)
    }

    // ---- batch 6: another user's public profile ----

    /** `users/{uid}` read by any signed-in user (the rules allow `get`, never `list`); null when the account does not exist. Public fields only. */
    suspend fun authorProfile(uid: String): AuthorProfile? {
        val d = db.collection("users").document(uid).get().await()
        if (!d.exists()) return null
        return AuthorProfile(
            uid = uid,
            displayName = d.getString("displayName").orEmpty(),
            bio = d.getString("bio").orEmpty().take(300),
            avatarUrl = reviewedAvatarUrl(d.getString("photoUrl").orEmpty(), d.getString("avatarReviewed").orEmpty()),
            memberSinceMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
        )
    }

    private fun published(uid: String) = db.collection("experiences").whereEqualTo("userId", uid).whereEqualTo("status", "approved")

    /** How many published experiences the user has (the `status == approved` filter is what lets the rules answer a query about someone else). */
    suspend fun authorPublishedCount(uid: String): Int = published(uid).count().get(AggregateSource.SERVER).await().count.toInt()

    /** A page of the user's published experiences, newest first. Index: userId + status + createdAt↓. */
    suspend fun authorExperiencesPage(uid: String, cursor: DocumentSnapshot?): ExperiencePage {
        var q: Query = published(uid).orderBy("createdAt", Query.Direction.DESCENDING)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(PAGE_SIZE).get().await()
        return ExperiencePage(snap.documents.mapNotNull { it.toExperience() }, snap.documents.lastOrNull(), snap.size() < PAGE_SIZE)
    }

    /**
     * Uploads a new avatar (JPEG bytes, see [ImageUtils.compressSquare]) to `avatars/{uid}/`, points `users/{uid}.photoUrl` at it
     * and returns the new URL. Each upload gets a fresh file name so image caches never show the old picture; the earlier files
     * are removed afterwards on a best-effort basis (a failed clean-up must not fail the change).
     */
    suspend fun uploadAvatar(uid: String, jpeg: ByteArray): String {
        val folder = storage.reference.child("avatars/$uid")
        val ref = folder.child("${UUID.randomUUID()}.jpg")
        ref.putBytes(jpeg, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
        val url = ref.downloadUrl.await().toString()
        db.collection("users").document(uid).update("photoUrl", url).await()
        runCatching { folder.listAll().await().items.filter { it.name != ref.name }.forEach { it.delete().await() } }
        return url
    }
}
