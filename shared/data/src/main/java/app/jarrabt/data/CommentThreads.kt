package app.jarrabt.data

/** One line of the comments list: a top-level comment, or a reply shown under its thread's first comment. */
data class CommentRow(val comment: Comment, val isReply: Boolean)

private const val MAX_THREAD_DEPTH = 20

/**
 * The top-level comment a comment belongs to. A comment without a parent, or whose parent is not in [byId] (deleted, hidden or
 * not loaded yet), is its own root. The step cap also ends a cycle, which the rules do not forbid on their own.
 */
fun commentRootId(comment: Comment, byId: Map<String, Comment>): String {
    var cur = comment
    var steps = 0
    while (cur.parentId.isNotBlank() && steps < MAX_THREAD_DEPTH) {
        cur = byId[cur.parentId] ?: break
        steps++
    }
    return if (steps >= MAX_THREAD_DEPTH) comment.id else cur.id
}

/**
 * Turns the flat, oldest-first list into threads: each top-level comment followed by its replies, oldest first. Replies are one
 * level deep (a reply to a reply sits in the same thread), and a reply whose parent is missing shows as its own top-level comment
 * so nothing disappears. Comments by [hiddenUsers] (blocked) and replies in a thread they started are dropped.
 */
fun threadComments(all: List<Comment>, hiddenUsers: Set<String> = emptySet()): List<CommentRow> {
    val byId = all.associateBy { it.id }
    val rootOf = all.associate { it.id to commentRootId(it, byId) }
    val repliesByRoot = all.filter { rootOf[it.id] != it.id }.groupBy { rootOf.getValue(it.id) }
    return buildList {
        for (root in all) {
            if (rootOf[root.id] != root.id || root.userId in hiddenUsers) continue
            add(CommentRow(root, isReply = false))
            repliesByRoot[root.id].orEmpty().filter { it.userId !in hiddenUsers }.forEach { add(CommentRow(it, isReply = true)) }
        }
    }
}

/** Where a reply to [target] is filed: a reply to a reply goes to the same thread, so this is always a top-level comment's id. */
fun replyParentId(target: Comment, all: List<Comment>): String = commentRootId(target, all.associateBy { it.id })

/** The text a comment edit may be saved with, or null when it is empty, unchanged, or too long. */
fun editedCommentText(original: String, edited: String): String? {
    val t = edited.trim()
    return if (t.isEmpty() || t == original.trim() || t.length > MAX_COMMENT_TEXT) null else t
}
