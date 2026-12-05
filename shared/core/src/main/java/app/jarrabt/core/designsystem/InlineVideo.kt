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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Video from a remote URL, played with the platform VideoView (no extra dependency).
 * Nothing is downloaded until the user taps play, so lists of experiences stay cheap on data.
 */
@Composable
fun InlineVideo(url: String, playLabel: String, errorLabel: String, modifier: Modifier = Modifier) {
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
            ) { Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp)) }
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
