package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {
    @Test fun guestHasNoSettings() {
        assertTrue(settingsSections(isGuest = true).isEmpty())
    }

    @Test fun signedInUserSeesThreeGroupsInOrder() {
        val s = settingsSections(isGuest = false)
        assertEquals(listOf(SettingsSectionId.CONTRIBUTIONS, SettingsSectionId.PRIVACY_SAFETY, SettingsSectionId.ACCOUNT), s.map { it.id })
        assertEquals(listOf(SettingsItem.SUGGEST_PLACE, SettingsItem.MY_SUGGESTIONS), s[0].items)
        assertEquals(listOf(SettingsItem.BLOCKED_USERS, SettingsItem.PRIVACY_POLICY), s[1].items)
        assertEquals(listOf(SettingsItem.SIGN_OUT, SettingsItem.DELETE_ACCOUNT), s[2].items)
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

    @Test fun privacyUrlUsesProjectHost() {
        assertEquals("https://demo-proj.web.app/privacy", privacyPolicyUrl(" demo-proj "))
        assertNull(privacyPolicyUrl(null))
        assertNull(privacyPolicyUrl("  "))
    }
}
