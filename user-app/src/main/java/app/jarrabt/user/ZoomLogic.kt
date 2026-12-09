package app.jarrabt.user

/** Pure math of the full-screen image viewer (Batch 2), kept apart from the gesture code so it can be unit tested. */
internal const val MAX_ZOOM = 4f
internal const val DOUBLE_TAP_ZOOM = 2.5f

/** The scale after a pinch of [change], never below 1 (no shrinking under the screen) and never above [MAX_ZOOM]. */
internal fun nextZoom(current: Float, change: Float): Float = (current * change).coerceIn(1f, MAX_ZOOM)

/** Double tap zooms in from the normal size and back out from any zoomed size. */
internal fun doubleTapZoom(current: Float): Float = if (current > 1.01f) 1f else DOUBLE_TAP_ZOOM

/** How far zoomed content may be dragged on one axis: the overhang on each side of a viewport of [viewport] pixels. */
internal fun maxPan(viewport: Float, scale: Float): Float = ((viewport * (scale - 1f)) / 2f).coerceAtLeast(0f)

internal fun clampPan(value: Float, viewport: Float, scale: Float): Float = maxPan(viewport, scale).let { value.coerceIn(-it, it) }
