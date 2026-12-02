package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState

/** The «المفضلة» tab (design page 6). Guests get a sign-in prompt instead of a list. */
@Composable
fun SavedPlacesScreen(session: AuthState.SignedIn, onOpen: (String) -> Unit) {
    if (session.isGuest) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.guest_cant_save), textAlign = TextAlign.Center)
        }
        return
    }
    val vm: SavedPlacesViewModel = viewModel(key = "saved-${session.uid}") { SavedPlacesViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    // The view model outlives the tab, so refresh on each visit (a place may have been un/saved elsewhere).
    LaunchedEffect(Unit) { vm.load() }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.saved_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary) }
        items(ui.places, key = { it.id }) { place ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                PlaceCard(place, categoryName = null, onClick = { onOpen(place.id) })
                TextButton(onClick = { vm.unsave(place) }) { Text(stringResource(R.string.btn_unsave_place)) }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.error != null -> {
                        Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error)
                        Button(onClick = vm::load) { Text(stringResource(R.string.retry)) }
                    }
                    ui.places.isEmpty() -> Text(stringResource(R.string.saved_empty))
                }
            }
        }
    }
}
