package app.jarrabt.core.designsystem

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage

/**
 * Video from a remote URL, played with the platform VideoView (no extra dependency).
 * Nothing is downloaded until the user taps play, so lists of experiences stay cheap on data.
 *
 * [posterUrl] (T21) draws a small image behind the play button. Without one the area is plain black, as before.
 */
@Composable
fun InlineVideo(
    url: String, playLabel: String, errorLabel: String, modifier: Modifier = Modifier,
    posterUrl: String? = null,
) {
    var started by remember(url) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }

    Box(
        modifier.fillMaxWidth().height(220.dp).clip(MaterialTheme.shapes.medium).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        when {
            failed -> Text(errorLabel, color = Color.White)
            !started -> Box(
                Modifier.fillMaxSize().clickable { started = true }.semantics { contentDescription = playLabel },
                contentAlignment = Alignment.Center,
            ) {
                if (posterUrl != null) AsyncImage(model = posterUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                // On a picture the white arrow needs a dark disc to stay visible.
                val disc = if (posterUrl != null) Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(8.dp) else Modifier
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = disc.size(64.dp))
            }
            else -> AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnPreparedListener { start() }
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        setVideoURI(Uri.parse(url))
                    }
                },
                onRelease = { it.stopPlayback() },
            )
        }
    }
}
