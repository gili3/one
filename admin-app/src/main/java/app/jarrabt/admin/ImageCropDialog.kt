package app.jarrabt.admin

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.jarrabt.data.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Preset crop shapes. The ratios match how each image is actually previewed in the user app. */
enum class CropPreset(val aspect: Float, val circle: Boolean, val outWidth: Int) {
    /** Place logo: shown as a circle (detail page 88dp, map marker). */
    LOGO(aspect = 1f, circle = true, outWidth = 512),
    /** Cover: detail page header (full width x 200dp ≈ 9:5) and the map card. */
    COVER(aspect = 9f / 5f, circle = false, outWidth = 1600),
    /** Official gallery: photo strip tiles (220dp x 160dp = 11:8). */
    GALLERY(aspect = 11f / 8f, circle = false, outWidth = 1600),
}

/**
 * Full-screen crop dialog: a fixed-ratio frame, the picture can be dragged and pinch-zoomed under it (it always
 * covers the frame). [onDone] gets a file Uri of the cropped JPEG. [onUseOriginal], when given, shows a
 * "use as is" button that skips cropping.
 */
@Composable
fun ImageCropDialog(
    uri: Uri,
    preset: CropPreset,
    title: String,
    onDone: (Uri) -> Unit,
    onCancel: () -> Unit,
    onUseOriginal: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    var working by remember(uri) { mutableStateOf(false) }
    var frame by remember(uri) { mutableStateOf(IntSize.Zero) }
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(uri) {
        val b = withContext(Dispatchers.IO) { runCatching { ImageUtils.decodeUpright(context, uri, 2048) }.getOrNull() }
        if (b == null) failed = true else bitmap = b
    }

    // Smallest scale at which the picture still covers the whole frame.
    fun minScale(b: Bitmap, f: IntSize): Float = max(f.width / b.width.toFloat(), f.height / b.height.toFloat())
    fun clampOffset(o: Offset, s: Float, b: Bitmap, f: IntSize): Offset = Offset(
        o.x.coerceIn(min(0f, f.width - b.width * s), 0f),
        o.y.coerceIn(min(0f, f.height - b.height * s), 0f),
    )

    // Start centred and fully covering the frame as soon as both the picture and the frame size are known.
    LaunchedEffect(bitmap, frame) {
        val b = bitmap
        if (b != null && frame.width > 0) {
            val s = minScale(b, frame)
            scale = s
            offset = clampOffset(Offset((frame.width - b.width * s) / 2f, (frame.height - b.height * s) / 2f), s, b, frame)
        }
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.crop_hint), color = Color.White.copy(alpha = 0.7f), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val frameW = min(maxWidth.value, maxHeight.value * preset.aspect)
                val frameH = frameW / preset.aspect
                val b = bitmap
                when {
                    failed -> Text(stringResource(R.string.crop_failed), color = Color.White)
                    b == null -> CircularProgressIndicator()
                    else -> {
                        val image = remember(b) { b.asImageBitmap() }
                        Canvas(
                            Modifier
                                .size(frameW.dp, frameH.dp)
                                .clipToBounds()
                                .onSizeChanged { frame = it }
                                .pointerInput(b, frame) {
                                    detectTransformGestures { centroid, pan, zoom, _ ->
                                        if (frame.width == 0) return@detectTransformGestures
                                        val lo = minScale(b, frame)
                                        val ns = (scale * zoom).coerceIn(lo, lo * 6f)
                                        // Zoom around the fingers, then follow the drag.
                                        val moved = centroid - (centroid - offset) * (ns / scale) + pan
                                        scale = ns
                                        offset = clampOffset(moved, ns, b, frame)
                                    }
                                },
                        ) {
                            drawImage(
                                image,
                                dstOffset = IntOffset(offset.x.roundToInt(), offset.y.roundToInt()),
                                dstSize = IntSize((b.width * scale).roundToInt(), (b.height * scale).roundToInt()),
                                filterQuality = FilterQuality.Medium,
                            )
                            if (preset.circle) {
                                // Dim everything outside the circle so the final round result is obvious.
                                val scrim = Path().apply {
                                    fillType = PathFillType.EvenOdd
                                    addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                                    addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
                                }
                                drawPath(scrim, Color.Black.copy(alpha = 0.55f))
                                drawCircle(Color.White, radius = size.minDimension / 2f, style = Stroke(width = 2.dp.toPx()))
                            } else {
                                drawRect(Color.White, size = Size(size.width, size.height), style = Stroke(width = 2.dp.toPx()))
                            }
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCancel, enabled = !working) { Text(stringResource(R.string.btn_cancel), color = Color.White) }
                if (onUseOriginal != null) {
                    OutlinedButton(onClick = onUseOriginal, enabled = !working) { Text(stringResource(R.string.crop_skip)) }
                }
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = bitmap != null && frame.width > 0 && !working,
                    onClick = {
                        val b = bitmap ?: return@Button
                        val f = frame
                        val s = scale
                        val o = offset
                        working = true
                        scope.launch {
                            // The visible frame, expressed in source-bitmap pixels.
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    ImageUtils.cropToFile(
                                        context, b,
                                        left = -o.x / s, top = -o.y / s, width = f.width / s, height = f.height / s,
                                        outW = preset.outWidth, outH = (preset.outWidth / preset.aspect).roundToInt(),
                                    )
                                }.getOrNull()
                            }
                            working = false
                            if (result != null) onDone(result) else failed = true
                        }
                    },
                ) { Text(stringResource(R.string.crop_confirm)) }
            }
        }
    }
}
