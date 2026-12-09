package app.jarrabt.data

/** Rows of the «الإعدادات» screen (design page 7). The UI maps each to its label, icon and action. */
enum class SettingsItem {
    SUGGEST_PLACE, MY_SUGGESTIONS,
    /** T25: the three notification switches (rows with a switch, not a destination). */
    NOTIFY_EXPERIENCES, NOTIFY_COMMENTS, NOTIFY_EVENTS,
    BLOCKED_USERS, PRIVACY_POLICY,
    /** Batch 5: «عن التطبيق» shows the version (information only); «تواصل مع الدعم» opens an email and exists only when a support address is configured. */
    ABOUT_APP, CONTACT_SUPPORT,
    SIGN_OUT, DELETE_ACCOUNT,
}

/** The notification category a switch row controls; null for every other row. */
fun SettingsItem.noticeCategory(): NoticeCategory? = when (this) {
    SettingsItem.NOTIFY_EXPERIENCES -> NoticeCategory.EXPERIENCES
    SettingsItem.NOTIFY_COMMENTS -> NoticeCategory.COMMENTS
    SettingsItem.NOTIFY_EVENTS -> NoticeCategory.EVENTS
    else -> null
}

enum class SettingsSectionId { CONTRIBUTIONS, NOTIFICATIONS, PRIVACY_SAFETY, ABOUT, ACCOUNT }

data class SettingsSection(val id: SettingsSectionId, val items: List<SettingsItem>)

/**
 * The settings groups in display order: مساهماتي · الإشعارات · الخصوصية والأمان · عن التطبيق · الحساب.
 * Guests have no settings (they see the sign-in screen), so the list is empty for them.
 * [canDeleteAccount] is false only for staff sessions, which delete nothing from this app (same rule as the shared account screen);
 * for everyone else «حذف الحساب» is always present and always last (Google Play requirement: never hidden or buried).
 */
fun settingsSections(isGuest: Boolean, canDeleteAccount: Boolean = true, hasSupportContact: Boolean = false): List<SettingsSection> {
    if (isGuest) return emptyList()
    return listOf(
        SettingsSection(SettingsSectionId.CONTRIBUTIONS, listOf(SettingsItem.SUGGEST_PLACE, SettingsItem.MY_SUGGESTIONS)),
        SettingsSection(SettingsSectionId.NOTIFICATIONS, listOf(SettingsItem.NOTIFY_EXPERIENCES, SettingsItem.NOTIFY_COMMENTS, SettingsItem.NOTIFY_EVENTS)),
        SettingsSection(SettingsSectionId.PRIVACY_SAFETY, listOf(SettingsItem.BLOCKED_USERS, SettingsItem.PRIVACY_POLICY)),
        SettingsSection(SettingsSectionId.ABOUT, listOfNotNull(SettingsItem.ABOUT_APP, SettingsItem.CONTACT_SUPPORT.takeIf { hasSupportContact })),
        SettingsSection(
            SettingsSectionId.ACCOUNT,
            if (canDeleteAccount) listOf(SettingsItem.SIGN_OUT, SettingsItem.DELETE_ACCOUNT) else listOf(SettingsItem.SIGN_OUT),
        ),
    )
}

/** Hosted privacy policy (Firebase Hosting `/privacy`), or null when the project id is unknown so the row can say so instead of opening nothing. */
fun privacyPolicyUrl(projectId: String?): String? =
    projectId?.trim()?.takeIf { it.isNotEmpty() }?.let { "https://$it.web.app/privacy" }

/** Batch 5: a support address is only used when it looks like one (no spaces, one @, a dot after it); blank or malformed means no support row. */
fun isValidSupportEmail(email: String): Boolean = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(email.trim())

/** `mailto:` link with the subject percent-encoded (spaces as %20, which mail apps expect), or null for an invalid address. */
fun supportMailto(email: String, subject: String): String? {
    if (!isValidSupportEmail(email)) return null
    val encoded = java.net.URLEncoder.encode(subject, "UTF-8").replace("+", "%20")
    return "mailto:${email.trim()}?subject=$encoded"
}

/** «الإصدار 0.1.0 (12)»-style text without the label: name and build number. */
fun appVersionText(versionName: String, versionCode: Int): String = "$versionName ($versionCode)"
