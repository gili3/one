package app.jarrabt.user

import app.jarrabt.data.Comment
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class CommentsAndErrorsTest {
    private fun c(id: String, at: Long, text: String = "t") = Comment(id, "e1", "u1", "n", text, at)

    @Test fun mergeKeepsOlderOnesAndPrefersFreshData() {
        val current = listOf(c("a", 1), c("b", 2, "old"))
        val fresh = listOf(c("b", 2, "new"), c("c", 3))
        val merged = mergeComments(current, fresh)
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
        assertEquals("new", merged[1].text)
    }

    @Test fun mergeSortsOldestFirst() =
        assertEquals(listOf("x", "y", "z"), mergeComments(listOf(c("z", 9)), listOf(c("y", 5), c("x", 1))).map { it.id })

    @Test fun firestoreFailuresShowTheirCode() {
        assertEquals("PERMISSION_DENIED", errorCodeOf(FirebaseFirestoreException("m", FirebaseFirestoreException.Code.PERMISSION_DENIED)))
        assertEquals("FAILED_PRECONDITION", errorCodeOf(FirebaseFirestoreException("m", FirebaseFirestoreException.Code.FAILED_PRECONDITION)))
    }

    @Test fun networkAndOtherFailuresGetShortCodes() {
        assertEquals("NETWORK", errorCodeOf(IOException("offline")))
        assertEquals("IllegalStateException", errorCodeOf(IllegalStateException("boom")))
    }
}
