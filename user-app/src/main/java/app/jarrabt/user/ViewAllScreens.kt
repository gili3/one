package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.forPhotoFeed

/** The three «عرض الكل» lists of the home screen (edit.md §2.5). The name is what is saved across rotation. */
enum class HomeList { LATEST, TOP_RATED, NEW_PLACES }

/** Full list of the newest experiences: the same cards as the home strip, one per row, loaded page by page. */
@Composable
fun LatestExperiencesScreen(onBack: () -> Unit, onOpenExperience: (String) -> Unit, onOpenPlace: (String) -> Unit) {
    val vm: LatestExperiencesViewModel = viewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val items = ui.items.filter { it.userId !in blocked }.forPhotoFeed()
    val state = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { val i = state.layoutInfo; (i.visibleItemsInfo.lastOrNull()?.index ?: -1) >= i.totalItemsCount - 3 && i.totalItemsCount > 0 } }
    LaunchedEffect(nearEnd, items.size, ui.loading, ui.loadingMore, ui.endReached) { if (nearEnd) vm.loadMore() }

    RefreshBox(loading = ui.loading, onRefresh = vm::reload, modifier = Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.fillMaxSize().systemBarsPadding(), state = state, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(SectionGap)) {
            item { ViewAllTop(stringResource(R.string.home_latest), onBack) }
            items(items, key = { it.id }) { e ->
                ExperienceCardSquare(e, onOpen = { onOpenExperience(e.id) }, onOpenPlace = { onOpenPlace(e.placeId) }, modifier = Modifier.fillMaxWidth())
            }
            item {
                ViewAllFooter(
                    loading = ui.loading || ui.loadingMore, failed = ui.failed || ui.loadMoreFailed, tag = if (ui.failed) "latest.all" else "latest.more",
                    empty = items.isEmpty() && ui.endReached && !ui.failed, emptyText = stringResource(R.string.viewall_latest_empty),
                    onRetry = { if (ui.failed) vm.reload() else vm.loadMore(manual = true) },
                )
            }
        }
    }
}

/** Full list of places for one home section: [HomeList.TOP_RATED] (ranked, with stars) or [HomeList.NEW_PLACES] (unrated, newest first). */
@Composable
fun HomePlacesListScreen(kind: HomeList, cityId: String?, onBack: () -> Unit, onOpenPlace: (String) -> Unit) {
    val vm: HomePlacesListViewModel = viewModel(key = "homeplaces-$kind-$cityId") { HomePlacesListViewModel(kind, cityId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val top = kind == HomeList.TOP_RATED
    RefreshBox(loading = ui.loading, onRefresh = vm::load, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().systemBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(SectionGap)) {
            item { ViewAllTop(stringResource(if (top) R.string.home_top else R.string.home_new_places), onBack) }
            items(ui.places, key = { it.id }) { place ->
                PlaceCardWide(place, ui.categoryNames[place.categoryId], showRating = top, onClick = { onOpenPlace(place.id) }, modifier = Modifier.fillMaxWidth())
            }
            item {
                ViewAllFooter(
                    loading = ui.loading, failed = ui.failed, tag = "home.places.all", empty = !ui.loading && !ui.failed && ui.places.isEmpty(),
                    emptyText = stringResource(if (top) R.string.viewall_top_empty else R.string.viewall_new_empty), onRetry = vm::load,
                )
            }
        }
    }
}

@Composable
private fun ViewAllTop(title: String, onBack: () -> Unit) {
    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ViewAllFooter(loading: Boolean, failed: Boolean, tag: String, empty: Boolean, emptyText: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator()
            failed -> androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LoadErrorText(tag)
                OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            empty -> EmptyState(emptyText)
        }
    }
}
