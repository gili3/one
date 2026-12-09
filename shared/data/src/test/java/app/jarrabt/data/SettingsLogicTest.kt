package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {
    @Test fun guestHasNoSettings() {
        assertTrue(settingsSections(isGuest = true).isEmpty())
    }

    @Test fun signedInUserSeesFiveGroupsInOrder() {
        val s = settingsSections(isGuest = false)
        assertEquals(listOf(SettingsSectionId.CONTRIBUTIONS, SettingsSectionId.NOTIFICATIONS, SettingsSectionId.PRIVACY_SAFETY, SettingsSectionId.ABOUT, SettingsSectionId.ACCOUNT), s.map { it.id })
        assertEquals(listOf(SettingsItem.SUGGEST_PLACE, SettingsItem.MY_SUGGESTIONS), s[0].items)
        assertEquals(listOf(SettingsItem.NOTIFY_EXPERIENCES, SettingsItem.NOTIFY_COMMENTS, SettingsItem.NOTIFY_EVENTS), s[1].items)
        assertEquals(listOf(SettingsItem.BLOCKED_USERS, SettingsItem.PRIVACY_POLICY), s[2].items)
        assertEquals(listOf(SettingsItem.ABOUT_APP), s[3].items) // no support row without a configured address
        assertEquals(listOf(SettingsItem.SIGN_OUT, SettingsItem.DELETE_ACCOUNT), s[4].items)
    }

    @Test fun supportRowAppearsOnlyWithAnAddressAndDeleteStaysLast() {
        val with = settingsSections(isGuest = false, hasSupportContact = true)
        assertEquals(listOf(SettingsItem.ABOUT_APP, SettingsItem.CONTACT_SUPPORT), with.first { it.id == SettingsSectionId.ABOUT }.items)
        assertEquals(SettingsItem.DELETE_ACCOUNT, with.flatMap { it.items }.last())
        assertTrue(SettingsItem.CONTACT_SUPPORT !in settingsSections(isGuest = false).flatMap { it.items })
    }

    @Test fun supportEmailValidationAndMailto() {
        assertTrue(isValidSupportEmail(" help@example.com "))
        assertTrue(!isValidSupportEmail(""))
        assertTrue(!isValidSupportEmail("help@example"))
        assertTrue(!isValidSupportEmail("he lp@example.com"))
        assertEquals("mailto:help@example.com?subject=Locway%20v0.1.0%20%281%29", supportMailto("help@example.com", "Locway v0.1.0 (1)"))
        assertNull(supportMailto("nope", "x"))
        assertEquals("0.1.0 (12)", appVersionText("0.1.0", 12))
    }

    @Test fun deleteAccountIsAlwaysPresentForNormalUsersAndNeverDuplicated() {
        val all = settingsSections(isGuest = false).flatMap { it.items }
        assertEquals(1, all.count { it == SettingsItem.DELETE_ACCOUNT })
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun staffSessionKeepsSignOutButNotDelete() {
        val all = settingsSections(isGuest = false, canDeleteAccount = false).flatMap { it.items }
        assertTrue(SettingsItem.SIGN_OUT in all)
        assertTrue(SettingsItem.DELETE_ACCOUNT !in all)
    }

    @Test fun eachNotificationSwitchControlsItsOwnCategoryAndNothingElseDoes() {
        val rows = settingsSections(isGuest = false).flatMap { it.items }
        val mapped = rows.mapNotNull { it.noticeCategory() }
        assertEquals(NoticeCategory.entries.toSet(), mapped.toSet())
        assertEquals(NoticeCategory.entries.size, mapped.size)
        assertNull(SettingsItem.SIGN_OUT.noticeCategory())
        assertNull(SettingsItem.BLOCKED_USERS.noticeCategory())
    }

    @Test fun privacyUrlUsesProjectHost() {
        assertEquals("https://demo-proj.web.app/privacy", privacyPolicyUrl(" demo-proj "))
        assertNull(privacyPolicyUrl(null))
        assertNull(privacyPolicyUrl("  "))
    }
}
