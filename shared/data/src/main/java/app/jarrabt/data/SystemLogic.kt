package app.jarrabt.data

/** Rows of the admin «النظام» hub (design page 11), in display order. */
enum class SystemSection { STAFF, TAXONOMY, MAINTENANCE, VERSIONS, AUDIT }

/**
 * Which hub sections this staff member sees. Staff management is Super-Admin only (the server enforces it too);
 * the others follow their permissions: `taxonomy.write`, `settings.write` (maintenance and minimum version), `audit.read`.
 */
fun systemSections(isSuperAdmin: Boolean, perms: Set<String>): List<SystemSection> {
    fun can(p: String) = isSuperAdmin || p in perms
    return buildList {
        if (isSuperAdmin) add(SystemSection.STAFF)
        if (can("taxonomy.write")) add(SystemSection.TAXONOMY)
        if (can("settings.write")) add(SystemSection.MAINTENANCE)
        if (can("settings.write")) add(SystemSection.VERSIONS)
        if (can("audit.read")) add(SystemSection.AUDIT)
    }
}

/** At most [max] names for the hub's staff preview, blank names replaced by [fallback] (e.g. the uid); the rest is counted. */
fun staffPreview(names: List<String>, fallbacks: List<String>, max: Int = 4): Pair<List<String>, Int> {
    val shown = names.indices.map { names[it].ifBlank { fallbacks.getOrElse(it) { "" } } }
    return shown.take(max) to (shown.size - max).coerceAtLeast(0)
}

/** Maintenance flag stored in `app_settings/maintenance`. A missing document means maintenance is off. */
data class MaintenanceState(val enabled: Boolean = false)

/**
 * Whether the user app shows the maintenance screen instead of the app. An unknown state (flag not read yet, or the read failed)
 * never blocks, so a network or rules problem cannot lock everyone out; staff sessions are let through so they can verify the app.
 */
fun maintenanceBlocks(state: MaintenanceState?, isStaff: Boolean): Boolean = state?.enabled == true && !isStaff

/** Version policy stored in `app_settings/versions`. 0 (or a missing document) means every installed version may run. */
data class VersionPolicy(val minUserVersionCode: Long = 0)

/**
 * Whether the user app must show the update screen. An unknown policy (not read yet, or the read failed) never blocks, so a network
 * or rules problem cannot lock everyone out, same as maintenance.
 */
fun updateRequired(policy: VersionPolicy?, installedVersionCode: Long): Boolean =
    policy != null && installedVersionCode < policy.minUserVersionCode

/** Largest versionCode Android accepts (Int.MAX_VALUE); the rules cap `minUserVersionCode` at the same value. */
const val MAX_VERSION_CODE = 2_100_000_000L

/**
 * Parses what the admin typed into the «الحد الأدنى للإصدار» field: digits only (Arabic-Indic digits accepted), 0..[MAX_VERSION_CODE].
 * Returns null for blank or invalid input so nothing is saved by guesswork; 0 is valid and means "every version may run".
 */
fun parseMinVersion(input: String): Long? {
    val digits = input.trim().map { c -> if (c in '\u0660'..'\u0669') '0' + (c - '\u0660') else c }.joinToString("")
    if (digits.isEmpty() || digits.length > 10 || !digits.all { it in '0'..'9' }) return null
    return digits.toLong().takeIf { it <= MAX_VERSION_CODE }
}

/** Raising the minimum locks out every installed build below it, so the screen asks for confirmation; lowering or keeping it does not. */
fun minVersionNeedsConfirm(current: Long, new: Long): Boolean = new > current
