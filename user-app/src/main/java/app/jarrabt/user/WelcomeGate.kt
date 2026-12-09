package app.jarrabt.user

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val PREFS = "welcome"
private const val KEY_DONE = "done"

private class WelcomePage(val icon: ImageVector, val title: Int, val body: Int)

private val PAGES = listOf(
    WelcomePage(Icons.Filled.Search, R.string.welcome_1_title, R.string.welcome_1_body),
    WelcomePage(Icons.Filled.Map, R.string.welcome_2_title, R.string.welcome_2_body),
    WelcomePage(Icons.Filled.Bookmark, R.string.welcome_3_title, R.string.welcome_3_body),
)

/** Shows the welcome pages once, on the first launch of the app (before sign-in); afterwards [content] directly. */
@Composable
fun WelcomeGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    fun seen() = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DONE, false) }.getOrDefault(false)
    var done by rememberSaveable { mutableStateOf(seen()) }
    if (done) { content(); return }
    var page by rememberSaveable { mutableStateOf(0) }
    fun finish() {
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply() }
        done = true
    }
    BackHandler(enabled = page > 0) { page -= 1 }
    val p = PAGES[page]
    val last = page == PAGES.lastIndex
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth()) {
            if (!last) TextButton(onClick = ::finish) { Text(stringResource(R.string.welcome_skip)) }
        }
        Spacer(Modifier.weight(1f))
        Icon(p.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(96.dp))
        Spacer(Modifier.height(24.dp))
        Text(stringResource(p.title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(p.body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
            PAGES.indices.forEach { i ->
                Spacer(
                    Modifier.size(if (i == page) 10.dp else 8.dp).clip(CircleShape)
                        .background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                )
            }
        }
        Button(onClick = { if (last) finish() else page += 1 }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (last) R.string.welcome_start else R.string.welcome_next))
        }
    }
}
