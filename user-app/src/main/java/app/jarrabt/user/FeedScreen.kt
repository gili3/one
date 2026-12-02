package app.jarrabt.user

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

@Composable
fun FeedScreen(session: app.jarrabt.auth.AuthState.SignedIn, onOpenPlace: (String) -> Unit, onOpenComments: (String) -> Unit, vm: FeedViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val client = remember { LocationServices.getFusedLocationProviderClient(context) }

    fun locate() {
        try {
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                .addOnSuccessListener { loc -> if (loc != null) vm.setLocation(loc.latitude, loc.longitude) }
        } catch (_: SecurityException) { /* permission revoked meanwhile: the notice stays */ }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) locate()
    }

    fun onNearby() {
        vm.selectMode(FeedMode.NEARBY)
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) locate()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.tab_feed), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = ui.mode == FeedMode.ALL, onClick = { vm.selectMode(FeedMode.ALL) }, label = { Text(stringResource(R.string.feed_all)) })
                    FilterChip(selected = ui.mode == FeedMode.NEARBY, onClick = ::onNearby, label = { Text(stringResource(R.string.feed_nearby)) })
                    FilterChip(selected = ui.mode == FeedMode.TOP, onClick = { vm.selectMode(FeedMode.TOP) }, label = { Text(stringResource(R.string.feed_top)) })
                }
                if (ui.mode == FeedMode.NEARBY) Text(stringResource(R.string.feed_nearby_note), style = MaterialTheme.typography.bodySmall)
            }
        }
        items(ui.items.filter { it.userId !in blocked }, key = { it.id }) { e -> ExperienceCard(e, session, onComments = { onOpenComments(e.id) }, onOpenPlace = { onOpenPlace(e.placeId) }) }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.loading -> CircularProgressIndicator()
                    ui.needsLocation -> {
                        Text(stringResource(R.string.feed_need_location), textAlign = TextAlign.Center)
                        Button(onClick = ::onNearby) { Text(stringResource(R.string.feed_allow_location)) }
                    }
                    ui.error != null -> {
                        Text(stringResource(ui.error!!), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                        Button(onClick = vm::refresh) { Text(stringResource(R.string.retry)) }
                    }
                    ui.items.isEmpty() -> Text(stringResource(R.string.exp_empty))
                    !ui.endReached -> OutlinedButton(onClick = vm::loadMore) { Text(stringResource(R.string.load_more)) }
                }
            }
        }
    }
}
