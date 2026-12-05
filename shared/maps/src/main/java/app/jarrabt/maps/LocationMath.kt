package app.jarrabt.maps

/** Below this zoom the pin covers too large an area to be a usable place location (~ street level is 16). */
internal const val MIN_CONFIRM_ZOOM = 14f

/** Zoom a tap on a far-out map jumps to, so one tap is enough to start refining. */
internal const val TAP_ZOOM = 15f

/** 6 decimals is about 0.1 m: plenty for a place, and keeps stored values short and stable. */
internal fun roundCoord(v: Double): Double = Math.round(v * 1_000_000.0) / 1_000_000.0

internal fun canConfirm(zoom: Float): Boolean = zoom >= MIN_CONFIRM_ZOOM
