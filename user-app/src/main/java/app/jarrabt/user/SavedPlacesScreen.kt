package app.jarrabt.user

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState
import app.jarrabt.core.designsystem.BrandChip
import app.jarrabt.core.designsystem.jarrabtGradient
import app.jarrabt.data.Event
import app.jarrabt.data.GroupCard
import app.jarrabt.data.MAX_GROUP_NAME
import app.jarrabt.data.PlaceGroup
import app.jarrabt.data.SavedSort
import app.jarrabt.data.formatEventRange
import app.jarrabt.data.isOver
import coil3.compose.AsyncImage
import java.util.Locale
import java.util.TimeZone
import app.jarrabt.data.zoneForCity

/** What the name dialog is for: a new group (optionally putting a saved place into it) or renaming one. */
private sealed interface NameDialog {
    data class Create(val thenAddPlaceId: String?) : NameDialog
    data class Rename(val group: PlaceGroup) : NameDialog
}

/**
 * «المفضلة» (design page 6): chips أماكن · فعاليات · مجموعات.
 * Places: saved places as result rows (category · distance · rating · open status) with remove / groups actions.
 * Events: saved events (finished ones are marked). Groups: the user's private collections as a two-column grid.
 * Guests get a sign-in prompt instead.
 */
@Composable
fun SavedPlacesScreen(session: AuthState.SignedIn, onOpen: (String) -> Unit, onOpenEvent: (String) -> Unit) {
    if (session.isGuest) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.guest_cant_save), textAlign = TextAlign.Center)
        }
        return
    }
    val vm: SavedViewModel = viewModel(key = "saved-${session.uid}") { SavedViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val location = rememberLocationRequester(onLocation = vm::setLocation, onFailed = vm::locationUnavailable)

    var nameDialog by remember { mutableStateOf<NameDialog?>(null) }
    var deleting by remember { mutableStateOf<PlaceGroup?>(null) }
    var pickerFor by remember { mutableStateOf<String?>(null) }

    // The view model outlives the tab: refresh on each visit (a place or event may have been un/saved elsewhere).
    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(ui.notice) {
        ui.notice?.let { Toast.makeText(context, context.getString(it), Toast.LENGTH_SHORT).show(); vm.consumeNotice() }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            stringResource(R.string.sav_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BrandChip(selected = ui.tab == SavedTab.PLACES, label = stringResource(R.string.sav_tab_places), onClick = { vm.selectTab(SavedTab.PLACES) }, compact = true)
            BrandChip(selected = ui.tab == SavedTab.EVENTS, label = stringResource(R.string.sav_tab_events), onClick = { vm.selectTab(SavedTab.EVENTS) }, compact = true)
            BrandChip(selected = ui.tab == SavedTab.GROUPS, label = stringResource(R.string.sav_tab_groups), onClick = { vm.selectTab(SavedTab.GROUPS) }, compact = true)
        }

        RefreshBox(loading = ui.loading || ui.eventsLoading, onRefresh = { if (ui.tab == SavedTab.EVENTS) vm.loadEvents() else vm.load() }, modifier = Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (ui.tab) {
                    SavedTab.PLACES -> {
                        ui.activeGroup?.let { g ->
                            item(key = "group_header") {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.sav_group_header, g.name), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    TextButton(onClick = vm::clearGroup) { Text(stringResource(R.string.sav_show_all)) }
                                }
                            }
                        }
                        if (ui.hits.size > 1 || ui.sort == SavedSort.NEAREST || ui.locating) item(key = "sort") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BrandChip(selected = ui.sort == SavedSort.RECENT, label = stringResource(R.string.sav_sort_recent), onClick = vm::selectRecent, compact = true)
                                    BrandChip(
                                        selected = ui.sort == SavedSort.NEAREST, label = stringResource(R.string.search_nearest), loading = ui.locating, compact = true,
                                        onClick = { vm.selectNearest(); if (ui.origin == null) location.ask() },
                                    )
                                }
                                if (ui.locationFailed) Text(stringResource(R.string.search_location_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        items(ui.hits, key = { it.place.id }) { hit ->
                            SearchPlaceRow(hit, onClick = { onOpen(hit.place.id) }) {
                                Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { vm.unsavePlace(hit.place.id) }, enabled = !ui.busy) { Text(stringResource(R.string.btn_unsave_place)) }
                                    TextButton(onClick = { pickerFor = hit.place.id }, enabled = !ui.busy) { Text(stringResource(R.string.sav_groups_action)) }
                                }
                            }
                        }
                        if (ui.hasMoreRefs && !ui.loading) item(key = "places_more") {
                            OutlinedButton(onClick = vm::loadMore, enabled = !ui.loadingMore, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(stringResource(if (ui.loadingMore) R.string.sav_loading_more else R.string.sav_load_more))
                            }
                        }
                        item(key = "places_state") {
                            StateFooter(
                                loading = ui.loading, error = ui.error, onRetry = vm::load,
                                emptyText = if (ui.hits.isEmpty() && !ui.loading && ui.error == null)
                                    stringResource(if (ui.groupFilter != null) R.string.sav_group_empty else R.string.saved_empty) else null,
                            )
                        }
                    }

                    SavedTab.EVENTS -> {
                        val now = System.currentTimeMillis()
                        items(ui.events, key = { it.id }) { e ->
                            SavedEventRow(e, zone = zoneForCity(ui.cities, e.cityId), over = e.isOver(now), onClick = { onOpenEvent(e.id) }, onRemove = { vm.unsaveEvent(e.id) }, enabled = !ui.busy)
                        }
                        item(key = "events_state") {
                            StateFooter(
                                loading = ui.eventsLoading, error = if (ui.eventsFailed) R.string.err_load else null, onRetry = vm::loadEvents,
                                emptyText = if (ui.events.isEmpty() && !ui.eventsLoading && !ui.eventsFailed) stringResource(R.string.sav_events_empty) else null,
                                errorTag = "saved.events",
                            )
                        }
                    }

                    SavedTab.GROUPS -> {
                        item(key = "new_group") {
                            OutlinedButton(onClick = { nameDialog = NameDialog.Create(null) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                Text(stringResource(R.string.sav_new_group))
                            }
                        }
                        // Two columns as in the design.
                        items(ui.groupCards.chunked(2), key = { row -> row.first().group.id }) { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { card ->
                                    GroupGridCard(
                                        card, Modifier.weight(1f),
                                        onOpen = { vm.openGroup(card.group.id) },
                                        onRename = { nameDialog = NameDialog.Rename(card.group) },
                                        onDelete = { deleting = card.group },
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        item(key = "groups_state") {
                            StateFooter(
                                loading = ui.loading, error = ui.error, onRetry = vm::load,
                                emptyText = if (ui.groupCards.isEmpty() && !ui.loading && ui.error == null) stringResource(R.string.sav_groups_empty) else null,
                            )
                        }
                    }
                }
            }
        }
    }

    nameDialog?.let { d ->
        val rename = (d as? NameDialog.Rename)?.group
        var text by remember(d) { mutableStateOf(rename?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { nameDialog = null },
            title = { Text(stringResource(if (rename == null) R.string.sav_new_group else R.string.sav_rename_group)) },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(MAX_GROUP_NAME) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.sav_group_name)) },
                    supportingText = { Text("${text.length}/$MAX_GROUP_NAME") },
                )
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank() && !ui.busy, onClick = {
                    when (d) {
                        is NameDialog.Create -> vm.createGroup(text, d.thenAddPlaceId)
                        is NameDialog.Rename -> vm.renameGroup(d.group.id, text)
                    }
                    nameDialog = null
                }) { Text(stringResource(R.string.btn_ok)) }
            },
            dismissButton = { TextButton(onClick = { nameDialog = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    deleting?.let { g ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.sav_delete_group)) },
            text = { Text(stringResource(R.string.sav_delete_group_confirm, g.name)) },
            confirmButton = { TextButton(onClick = { vm.deleteGroup(g.id); deleting = null }) { Text(stringResource(R.string.btn_ok)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    pickerFor?.let { placeId ->
        val place = ui.places[placeId]
        var selected by remember(placeId) { mutableStateOf(ui.refs.firstOrNull { it.placeId == placeId }?.groupIds.orEmpty().toSet()) }
        AlertDialog(
            onDismissRequest = { pickerFor = null },
            title = { Text(stringResource(R.string.sav_picker_title, place?.name.orEmpty())) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ui.groups.isEmpty()) Text(stringResource(R.string.sav_picker_none))
                    ui.groups.forEach { g ->
                        Row(
                            Modifier.fillMaxWidth().clickable { selected = if (g.id in selected) selected - g.id else selected + g.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = g.id in selected, onCheckedChange = { selected = if (it) selected + g.id else selected - g.id })
                            Text(g.name)
                        }
                    }
                    TextButton(onClick = { pickerFor = null; nameDialog = NameDialog.Create(placeId) }) { Text(stringResource(R.string.sav_new_group)) }
                }
            },
            confirmButton = {
                TextButton(enabled = !ui.busy, onClick = { vm.setPlaceGroups(placeId, ui.groups.map { it.id }.filter { it in selected }); pickerFor = null }) {
                    Text(stringResource(R.string.sav_picker_save))
                }
            },
            dismissButton = { TextButton(onClick = { pickerFor = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

@Composable
private fun StateFooter(loading: Boolean, error: Int?, onRetry: () -> Unit, emptyText: String?, errorTag: String = "saved.load") {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            loading -> CircularProgressIndicator()
            error != null -> {
                LoadErrorText(errorTag, error, TextAlign.Center)
                Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            emptyText != null -> Text(emptyText, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Group card from the design: image block, group name, «[N] أماكن». Tap opens the group; the menu renames or deletes it. */
@Composable
private fun GroupGridCard(card: GroupCard, modifier: Modifier, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(modifier.clickable(onClick = onOpen), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(14.dp))) {
                if (card.coverUrl.isNotBlank()) {
                    AsyncImage(model = card.coverUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                        Text(card.group.name.take(1), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(card.group.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.sav_group_menu))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.sav_rename_group)) }, onClick = { menu = false; onRename() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.sav_delete_group)) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            Text(stringResource(R.string.sav_group_count, card.placeCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Saved event row: cover/letter, title, when, where; finished events are marked «انتهت». */
@Composable
private fun SavedEventRow(event: Event, zone: TimeZone, over: Boolean, onClick: () -> Unit, onRemove: () -> Unit, enabled: Boolean) {
    val whenText = remember(event.startsAtMillis, event.endsAtMillis, zone) {
        formatEventRange(event.startsAtMillis, event.endsAtMillis, zone, Locale.getDefault())
    }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp)) {
        Column {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp))) {
                    if (event.coverUrl.isNotBlank()) {
                        AsyncImage(model = event.coverUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Box(Modifier.fillMaxSize().jarrabtGradient(), contentAlignment = Alignment.Center) {
                            Text(event.title.take(1), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(event.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(whenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (over) stringResource(R.string.sav_event_over) else event.placeName.ifBlank { event.locationText },
                        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold,
                        color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TextButton(onClick = onRemove, enabled = enabled, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.sav_event_remove)) }
        }
    }
}
