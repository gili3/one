package app.jarrabt.user

import app.jarrabt.core.designsystem.starTint
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.data.Place
import app.jarrabt.data.ratingBars
import java.util.Locale

@Composable
fun RatingsScreen(placeId: String, session: AuthState.SignedIn, onBack: () -> Unit, onOpenComments: (String) -> Unit, onOpenExperience: (String) -> Unit = {}) {
    val vm: RatingsViewModel = viewModel(key = "ratings-$placeId") { RatingsViewModel(placeId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()

    RefreshBox(loading = ui.loading, onRefresh = vm::retry, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().systemBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) } }
            item {
                Text(stringResource(R.string.ratings_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                ui.place?.let { Text(it.name, style = MaterialTheme.typography.titleMedium) }
            }
            ui.place?.let { place -> item { Histogram(place, selected = ui.star, onSelect = vm::selectStar) } }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = ui.star == null, onClick = { vm.selectStar(null) }, label = { Text(stringResource(R.string.chip_all)) })
                    (5 downTo 1).forEach { s ->
                        FilterChip(selected = ui.star == s, onClick = { vm.selectStar(s) }, label = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Text("$s"); androidx.compose.material3.Icon(Icons.Filled.Star, contentDescription = null, tint = starTint(), modifier = Modifier.size(14.dp)) } })
                    }
                }
            }
            if (ui.star == null) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !ui.topFirst, onClick = { vm.setTopFirst(false) }, label = { Text(stringResource(R.string.sort_newest)) })
                        FilterChip(selected = ui.topFirst, onClick = { vm.setTopFirst(true) }, label = { Text(stringResource(R.string.sort_top)) })
                    }
                }
            }
            items(ui.items.filter { it.userId !in blocked }, key = { it.id }) { e ->
                ExperienceCard(e, session, onComments = { onOpenComments(e.id) }, onOpen = { onOpenExperience(e.id) })
            }
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        ui.loading -> CircularProgressIndicator()
                        ui.error != null -> {
                            LoadErrorText("ratings.load", ui.error!!)
                            Button(onClick = vm::retry) { Text(stringResource(R.string.retry)) }
                        }
                        ui.items.isEmpty() -> Text(stringResource(R.string.ratings_empty))
                        !ui.endReached -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.load_more)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Histogram(place: Place, selected: Int?, onSelect: (Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (place.ratingCount == 0L) "–" else String.format(Locale.US, "%.1f", place.ratingAvg),
                style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
            )
            Column {
                Stars(place.ratingAvg.toInt().coerceIn(0, 5), size = 18)
                Text(ratingText(place), style = MaterialTheme.typography.bodySmall)
            }
        }
        ratingBars(place.ratingDist).forEach { bar ->
            Row(
                Modifier.fillMaxWidth().height(28.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = { onSelect(if (selected == bar.star) null else bar.star) }, modifier = Modifier.width(56.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Text("${bar.star}", style = MaterialTheme.typography.bodySmall); androidx.compose.material3.Icon(Icons.Filled.Star, contentDescription = null, tint = starTint(), modifier = Modifier.size(14.dp)) }
                }
                Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    if (bar.fraction > 0f) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(bar.fraction).background(MaterialTheme.colorScheme.primary))
                    }
                }
                Text(bar.count.toString(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(32.dp))
            }
        }
    }
}
