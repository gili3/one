package app.jarrabt.user

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.jarrabt.data.IncomingNotice
import app.jarrabt.data.NoticeCategory
import app.jarrabt.data.NoticeType
import app.jarrabt.data.link
import app.jarrabt.data.parseNotice
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * T25: receives the data-only pushes the server sends (experience reviewed, new comment on my experience, new event in a city I follow)
 * and shows each as a notification built from this app's own string resources. Tapping it opens the place or event through the same
 * `jarrabt://` link path as a shared link (T24).
 */
class JarrabtMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** A new token for the signed-in, non-guest account is registered at once; for anyone else the app start registers it after sign-in. */
    override fun onNewToken(token: String) {
        val user = FirebaseAuth.getInstance().currentUser?.takeIf { !it.isAnonymous } ?: return
        scope.launch { NotificationSync(applicationContext).registerToken(user.uid, token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val uid = FirebaseAuth.getInstance().currentUser?.takeIf { !it.isAnonymous }?.uid ?: return
        val prefs = NotificationStore(this).prefs(uid)
        val notice = parseNotice(message.data, uid, prefs) ?: return
        // Kept in the in-app inbox even when the system notification cannot be shown (no permission).
        val now = System.currentTimeMillis()
        NoticeInbox.add(
            this, uid,
            InboxItem("${notice.type.wire}:${notice.target.id}:$now", notice.target.kind.name, notice.target.id, title(this, notice), text(this, notice), now, false),
        )
        show(this, notice)
    }
}

private fun channelOf(category: NoticeCategory): Pair<String, Int> = when (category) {
    NoticeCategory.EXPERIENCES -> "notice_experiences" to R.string.notice_channel_experiences
    NoticeCategory.COMMENTS -> "notice_comments" to R.string.notice_channel_comments
    NoticeCategory.EVENTS -> "notice_events" to R.string.notice_channel_events
}

internal fun title(ctx: Context, n: IncomingNotice): String = ctx.getString(
    when (n.type) {
        NoticeType.EXPERIENCE_APPROVED -> R.string.notice_exp_approved_title
        NoticeType.EXPERIENCE_REJECTED -> R.string.notice_exp_rejected_title
        NoticeType.COMMENT_NEW -> R.string.notice_comment_title
        NoticeType.EVENT_NEW -> R.string.notice_event_title
        NoticeType.EVENT_REMINDER -> R.string.notice_event_reminder_title
    },
)

/** Names missing from the message simply drop out of the sentence, never leaving an empty «» pair. */
internal fun text(ctx: Context, n: IncomingNotice): String = when (n.type) {
    NoticeType.EXPERIENCE_APPROVED ->
        if (n.placeName.isEmpty()) ctx.getString(R.string.notice_exp_approved_text) else ctx.getString(R.string.notice_exp_approved_text_place, n.placeName)
    NoticeType.EXPERIENCE_REJECTED ->
        if (n.placeName.isEmpty()) ctx.getString(R.string.notice_exp_rejected_text) else ctx.getString(R.string.notice_exp_rejected_text_place, n.placeName)
    NoticeType.COMMENT_NEW -> when {
        n.userName.isNotEmpty() && n.placeName.isNotEmpty() -> ctx.getString(R.string.notice_comment_text_both, n.userName, n.placeName)
        n.userName.isNotEmpty() -> ctx.getString(R.string.notice_comment_text_user, n.userName)
        else -> ctx.getString(R.string.notice_comment_text)
    }
    NoticeType.EVENT_NEW -> if (n.eventTitle.isEmpty()) ctx.getString(R.string.notice_event_text) else n.eventTitle
    NoticeType.EVENT_REMINDER ->
        if (n.eventTitle.isEmpty()) ctx.getString(R.string.notice_event_reminder_text) else ctx.getString(R.string.notice_event_reminder_text_title, n.eventTitle)
}

private fun show(ctx: Context, n: IncomingNotice) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return // no permission: nothing can be shown (the switches stay as the user set them)
    val link = n.link() ?: return
    runCatching {
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val (channelId, channelName) = channelOf(n.type.category)
        manager.createNotificationChannel(NotificationChannel(channelId, ctx.getString(channelName), NotificationManager.IMPORTANCE_DEFAULT))
        // An explicit component keeps the link inside this app; MainActivity (singleTask) reads it in onCreate or onNewIntent.
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(link), ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(ctx, link.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val body = text(ctx, n)
        val notification = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title(ctx, n))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        // One notification per place/event and kind, so a second comment on the same place updates the first instead of piling up.
        manager.notify("${n.type.wire}:$link", 0, notification)
    }
}
