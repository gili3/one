package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.core.designsystem.BrandChip
import app.jarrabt.data.ExploreSort

/**
 * edit.md §5 `ExploreScreen`: good and new content together. Default order = most liked in the last 30 days (computed on the server,
 * refreshed every 10 minutes); «الأحدث» is the second filter. The like count on a card updates at once (shared [LikeStore] state).
 */
@Composable
fun ExploreScreen(session: AuthState.SignedIn, onOpenExperience: (String) -> Unit, onOpenPlace: (String) -> Unit, vm: ExploreViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val list = ui.current
    val items = list.items.filter { it.userId !in blocked }

    RefreshBox(loading = list.loading && items.isEmpty(), onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(SectionGap)) {
            item(key = "sorts") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BrandChip(selected = ui.sort == ExploreSort.TOP, label = stringResource(R.string.explore_sort_top), onClick = { vm.select(ExploreSort.TOP) }, compact = true)
                    BrandChip(selected = ui.sort == ExploreSort.LATEST, label = stringResource(R.string.explore_sort_latest), onClick = { vm.select(ExploreSort.LATEST) }, compact = true)
                }
            }
            items(items, key = { it.id }) { e ->
                ExperienceCardSquare(
                    e, onOpen = { onOpenExperience(e.id) }, onOpenPlace = { onOpenPlace(e.placeId) }, modifier = Modifier.fillMaxWidth(),
                    footer = { LikeButton(e.id, e.likeCount, session, authorId = e.userId) },
                )
            }
            item(key = "footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    when {
                        list.loading -> CircularProgressIndicator()
                        list.error -> androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LoadErrorText("explore.load")
                            OutlinedButton(onClick = { vm.loadMore(manual = true) }) { Text(stringResource(R.string.retry)) }
                        }
                        list.loaded && items.isEmpty() && list.end -> EmptyState(stringResource(R.string.explore_empty))
                        !list.end -> LaunchedEffect(list.items.size, ui.sort) { vm.loadMore() } // reaching the footer reads the next page
                    }
                }
            }
        }
    }
}
