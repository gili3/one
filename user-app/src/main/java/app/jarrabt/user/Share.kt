package app.jarrabt.user

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.jarrabt.data.ShareKind
import app.jarrabt.data.appLink
import app.jarrabt.data.mapsLink
import app.jarrabt.data.shareBody
import app.jarrabt.data.shareLink

/** Opens the system share sheet with [text] (T24). */
fun shareText(context: Context, text: String, chooserTitle: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, chooserTitle))
}

/**
 * Share control for a place or an event. It needs no website: the message carries the name, the details, a map link when the
 * place has a position, and a `jarrabt://` code that the recipient opens by tapping it or by pasting the message into the app's search box.
 * When the project's website host is configured at build time (`LINK_HOST`), its tappable link is added as well.
 */
/** The share action of one place / event / experience (opens the system share sheet), or null when it has no link. A labelled button can use it as well as [ShareButton]. */
@Composable
fun rememberShareAction(kind: ShareKind, id: String, name: String, detail: String = "", lat: Double = 0.0, lng: Double = 0.0): (() -> Unit)? {
    val code = appLink(kind, id) ?: return null
    val context = LocalContext.current
    val title = stringResource(R.string.share)
    val heading = when (kind) {
        ShareKind.EVENT -> stringResource(R.string.share_event_label, name)
        ShareKind.EXPERIENCE -> stringResource(R.string.share_experience_label, name)
        ShareKind.PLACE -> name
    }
    val hint = stringResource(R.string.share_open_hint)
    val text = shareBody(heading, detail, mapsLink(lat, lng), shareLink(BuildConfig.LINK_HOST, kind, id), hint, code)
    return { shareText(context, text, title) }
}

@Composable
fun ShareButton(
    kind: ShareKind, id: String, name: String, detail: String = "", lat: Double = 0.0, lng: Double = 0.0,
    modifier: Modifier = Modifier, tonal: Boolean = false,
) {
    val share = rememberShareAction(kind, id, name, detail, lat, lng) ?: return
    val icon = @Composable { Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share)) }
    Box(modifier) {
        if (tonal) FilledTonalIconButton(onClick = share) { icon() }
        else IconButton(onClick = share) { icon() }
    }
}
