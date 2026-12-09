package app.jarrabt.user

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import app.jarrabt.data.Event

/** Length given to an event that has no end time, so the calendar entry is not zero-length. */
const val DEFAULT_EVENT_DURATION_MILLIS = 2L * 60 * 60 * 1000

/** End of the calendar entry: the event's own end when it is after the start, else start + 2 hours. */
fun calendarEndMillis(startMillis: Long, endMillis: Long?): Long =
    if (endMillis != null && endMillis > startMillis) endMillis else startMillis + DEFAULT_EVENT_DURATION_MILLIS

/** Place shown in the calendar entry: the listed place's name when there is one, else the free-text location. */
fun calendarLocation(event: Event): String =
    listOf(event.placeName.trim(), event.locationText.trim()).filter { it.isNotEmpty() }.distinct().joinToString("، ")

/** Query for a map search of an event that has no listed place (free-text location only); null when there is nothing to search. */
fun eventMapSearchUri(event: Event): String? {
    val text = event.locationText.trim()
    return if (text.isEmpty()) null else "geo:0,0?q=" + Uri.encode(text)
}

/**
 * Opens the calendar app's "new event" screen pre-filled. Uses the insert intent, so the app needs no calendar permission
 * and the person confirms before anything is saved.
 */
fun addEventToCalendar(context: Context, event: Event) {
    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, event.title)
        .putExtra(CalendarContract.Events.EVENT_LOCATION, calendarLocation(event))
        .putExtra(CalendarContract.Events.DESCRIPTION, event.description.take(1000))
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.startsAtMillis)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, calendarEndMillis(event.startsAtMillis, event.endsAtMillis))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.err_no_calendar_app, Toast.LENGTH_SHORT).show()
    }
}

/** Opens a map search for the event's free-text location. */
fun openEventLocation(context: Context, event: Event) {
    val uri = eventMapSearchUri(event) ?: return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.err_no_map_app, Toast.LENGTH_SHORT).show()
    }
}
