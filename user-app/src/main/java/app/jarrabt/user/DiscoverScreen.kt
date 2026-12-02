package app.jarrabt.user

import androidx.compose.foundation.layout.fillMaxSize

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import app.jarrabt.core.designsystem.jarrabtGradient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceSort
import coil3.compose.AsyncImage
import java.util.Locale

@Composable
fun DiscoverScreen(onOpen: (String) -> Unit, vm: DiscoverViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val categoryNames = ui.categories.associate { it.id to it.name }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                if (ui.metaLoaded && ui.cities.isEmpty()) Text(stringResource(R.string.no_city))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.cities.forEach { c ->
                        FilterChip(selected = ui.cityId == c.id, onClick = { vm.selectCity(c.id) }, label = { Text(c.name) })
                    }
                }
                OutlinedTextField(
                    value = ui.query, onValueChange = vm::setQuery, singleLine = true,
                    label = { Text(stringResource(R.string.search_hint)) }, modifier = Modifier.fillMaxWidth(),
                    leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.Search, contentDescription = null) },
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = ui.categoryId == null, onClick = { vm.selectCategory(null) }, label = { Text(stringResource(R.string.chip_all)) })
                    ui.categories.forEach { c ->
                        FilterChip(selected = ui.categoryId == c.id, onClick = { vm.selectCategory(c.id) }, label = { Text(c.name) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = ui.sort == PlaceSort.TOP, onClick = { vm.selectSort(PlaceSort.TOP) }, label = { Text(stringResource(R.string.sort_top)) })
                    FilterChip(selected = ui.sort == PlaceSort.NEWEST, onClick = { vm.selectSort(PlaceSort.NEWEST) }, label = { Text(stringResource(R.string.sort_newest)) })
                }
            }
        }
        items(ui.places, key = { it.id }) { place ->
            PlaceCard(place, categoryNames[place.categoryId], onClick = { onOpen(place.id) })
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.error != null -> {
                        Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                        Button(onClick = { if (ui.metaLoaded) vm.refresh() else vm.loadMeta() }) { Text(stringResource(R.string.retry)) }
                    }
                    ui.places.isEmpty() && ui.metaLoaded && ui.cities.isNotEmpty() -> Text(stringResource(R.string.empty_places))
                    !ui.endReached -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.load_more)) }
                }
            }
        }
    }
}
