package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {
    @Test fun guestHasNoSettings() {
        assertTrue(settingsSections(isGuest = true).isEmpty())
    }

    @Test fun signedInUserSeesFourGroupsInOrder() {
        val s = settingsSections(isGuest = false)
        assertEquals(listOf(SettingsSectionId.CONTRIBUTIONS, SettingsSectionId.NOTIFICATIONS, SettingsSectionId.PRIVACY_SAFETY, SettingsSectionId.ACCOUNT), s.map { it.id })
        assertEquals(listOf(SettingsItem.SUGGEST_PLACE, SettingsItem.MY_SUGGESTIONS), s[0].items)
        assertEquals(listOf(SettingsItem.NOTIFY_EXPERIENCES, SettingsItem.NOTIFY_COMMENTS, SettingsItem.NOTIFY_EVENTS), s[1].items)
        assertEquals(listOf(SettingsItem.BLOCKED_USERS, SettingsItem.PRIVACY_POLICY), s[2].items)
        assertEquals(listOf(SettingsItem.SIGN_OUT, SettingsItem.DELETE_ACCOUNT), s[3].items)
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
