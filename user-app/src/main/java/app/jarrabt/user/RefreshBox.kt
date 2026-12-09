package app.jarrabt.user

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pull-to-refresh around any scrolling screen, so a stale or failed page can be reloaded without leaving the app.
 *
 * [loading] is the screen's own "a load is running" flag. The pull indicator stays until that flag has gone up and
 * down again (or a safety timeout passes), so screens whose loader does not expose a separate "refreshing" state still work.
 * The content must be scrollable (a list or a vertically scrolling column) for the pull gesture to start.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshBox(loading: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var pulled by remember { mutableStateOf(false) }
    val currentLoading by rememberUpdatedState(loading)
    LaunchedEffect(pulled) {
        if (!pulled) return@LaunchedEffect
        val started = withTimeoutOrNull(1_500L) { snapshotFlow { currentLoading }.first { it } } != null
        if (started) withTimeoutOrNull(20_000L) { snapshotFlow { currentLoading }.first { !it } }
        pulled = false
    }
    PullToRefreshBox(
        isRefreshing = pulled,
        onRefresh = { if (!pulled) { pulled = true; onRefresh() } },
        modifier = modifier,
    ) { content() }
}
