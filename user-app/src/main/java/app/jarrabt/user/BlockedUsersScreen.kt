package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jarrabt.auth.AuthState
import app.jarrabt.data.SafetyRepository
import kotlinx.coroutines.launch

@Composable
fun BlockedUsersScreen(session: AuthState.SignedIn, onBack: () -> Unit) {
    val blocked by BlockList.ids.collectAsStateWithLifecycle()
    val repo = remember { SafetyRepository() }
    val names = remember { mutableStateMapOf<String, String>() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(blocked) {
        blocked.filter { it !in names }.forEach { id -> names[id] = runCatching { repo.displayName(id) }.getOrNull().orEmpty() }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.btn_back)) }
        Text(stringResource(R.string.blocked_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        if (blocked.isEmpty()) Text(stringResource(R.string.blocked_empty))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(blocked.toList(), key = { it }) { id ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(names[id]?.takeIf { it.isNotBlank() } ?: stringResource(R.string.blocked_unknown))
                    OutlinedButton(onClick = { scope.launch { runCatching { BlockList.unblock(session.uid, id) } } }) {
                        Text(stringResource(R.string.unblock_action))
                    }
                }
            }
        }
    }
}
