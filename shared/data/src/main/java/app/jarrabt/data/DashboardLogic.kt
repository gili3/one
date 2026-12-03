package app.jarrabt.data

/** The four counters of the admin home page, in display order. `permission == null` means any staff member may see it. */
enum class DashboardCard(val permission: String?) {
    PENDING("experiences.moderate"),
    REPORTS("reports.manage"),
    USERS(null),
    EVENTS(null),
}

/** Cards a role may see; each one matches what the Firestore rules let that role count. */
fun visibleDashboardCards(can: (String) -> Boolean): List<DashboardCard> =
    DashboardCard.values().filter { c -> c.permission == null || can(c.permission) }

/** A counter that has not loaded (or failed) shows a dash, never a false zero. */
fun countText(n: Int?): String = n?.toString() ?: "–"
