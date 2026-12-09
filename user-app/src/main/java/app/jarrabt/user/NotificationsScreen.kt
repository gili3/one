package app.jarrabt.user

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jarrabt.auth.AuthState
import app.jarrabt.data.ShareKind

/** The inbox of received notifications (newest first). Tapping one marks it read and opens its place or event. */
@Composable
fun NotificationsScreen(session: AuthState.SignedIn, onBack: () -> Unit, onOpen: (ShareKind, String) -> Unit) {
    val ctx = LocalContext.current
    val tick by NoticeInbox.changes.collectAsState()
    val items = remember(tick, session.uid) { NoticeInbox.list(ctx, session.uid) }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.notifs_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (items.any { !it.read }) TextButton(onClick = { NoticeInbox.markAllRead(ctx, session.uid) }) { Text(stringResource(R.string.notifs_mark_all)) }
            if (items.isNotEmpty()) TextButton(onClick = { NoticeInbox.clear(ctx, session.uid) }) { Text(stringResource(R.string.notifs_clear)) }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.notifs_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { n ->
                    Card(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable {
                            NoticeInbox.markRead(ctx, session.uid, n.id)
                            runCatching { ShareKind.valueOf(n.kind) }.getOrNull()?.let { onOpen(it, n.targetId) }
                        },
                    ) {
                        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(if (n.read) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(n.title, style = MaterialTheme.typography.titleSmall)
                                Text(n.text, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    DateUtils.getRelativeTimeSpanString(n.atMillis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
