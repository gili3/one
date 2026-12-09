package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommentThreadsTest {
    private fun c(id: String, user: String = "u1", parent: String = "", at: Long = 0) =
        Comment(id, "e1", user, "n-$user", "t-$id", at, parent)

    private fun ids(rows: List<CommentRow>) = rows.map { (if (it.isReply) "  " else "") + it.comment.id }

    @Test fun topLevelOnlyKeepsOrder() =
        assertEquals(listOf("a", "b", "c"), ids(threadComments(listOf(c("a"), c("b"), c("c")))))

    @Test fun repliesSitUnderTheirParentOldestFirst() {
        val all = listOf(c("a"), c("b"), c("r1", parent = "a"), c("c"), c("r2", parent = "a"), c("r3", parent = "b"))
        assertEquals(listOf("a", "  r1", "  r2", "b", "  r3", "c"), ids(threadComments(all)))
    }

    @Test fun aReplyToAReplyStaysInTheSameThread() {
        val all = listOf(c("a"), c("r1", parent = "a"), c("r2", parent = "r1"))
        assertEquals(listOf("a", "  r1", "  r2"), ids(threadComments(all)))
        assertEquals("a", replyParentId(all[2], all))
        assertEquals("a", replyParentId(all[0], all))
    }

    @Test fun aReplyWithAMissingParentShowsAsTopLevel() =
        assertEquals(listOf("a", "orphan"), ids(threadComments(listOf(c("a"), c("orphan", parent = "gone")))))

    @Test fun aCycleDoesNotLoopForever() {
        val all = listOf(c("x", parent = "y"), c("y", parent = "x"))
        assertEquals(2, threadComments(all).size)
    }

    @Test fun blockedUsersAndTheirThreadsAreDropped() {
        val all = listOf(c("a", user = "bad"), c("r1", user = "ok", parent = "a"), c("b", user = "ok"), c("r2", user = "bad", parent = "b"))
        assertEquals(listOf("b"), ids(threadComments(all, hiddenUsers = setOf("bad"))))
    }

    @Test fun editAcceptsOnlyARealChange() {
        assertEquals("جديد", editedCommentText("قديم", "  جديد "))
        assertNull(editedCommentText("قديم", "قديم "))
        assertNull(editedCommentText("قديم", "   "))
        assertNull(editedCommentText("قديم", "x".repeat(MAX_COMMENT_TEXT + 1)))
    }
}
