package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.auth.AuthState

@Composable
fun SavedPlacesScreen(session: AuthState.SignedIn, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm: SavedPlacesViewModel = viewModel(key = "saved-${session.uid}") { SavedPlacesViewModel(session.uid) }
    val ui by vm.ui.collectAsStateWithLifecycle()

    LazyColumn(
        Modifier.fillMaxSize().systemBarsPadding(),
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) } }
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
