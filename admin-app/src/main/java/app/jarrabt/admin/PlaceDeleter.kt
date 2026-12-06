package app.jarrabt.admin

import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

/** Deletes a place. The only allowed route is the `deletePlace` function (it needs `places.delete` and refuses a place that experiences or events still point to). */
fun interface PlaceDeleter {
    suspend fun delete(placeId: String)
}

class FunctionsPlaceDeleter(private val functions: FirebaseFunctions) : PlaceDeleter {
    override suspend fun delete(placeId: String) {
        functions.getHttpsCallable("deletePlace").call(mapOf("placeId" to placeId)).await()
    }
}
