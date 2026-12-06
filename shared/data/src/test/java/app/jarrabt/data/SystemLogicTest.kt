package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SystemLogicTest {
    @Test fun superAdminSeesEverythingInOrder() {
        assertEquals(
            listOf(SystemSection.STAFF, SystemSection.TAXONOMY, SystemSection.MAINTENANCE, SystemSection.VERSIONS, SystemSection.AUDIT),
            systemSections(true, emptySet()),
        )
    }

    @Test fun staffSeesOnlyWhatTheirPermissionsAllow() {
        assertEquals(listOf(SystemSection.AUDIT), systemSections(false, setOf("audit.read", "reports.manage")))
        assertEquals(listOf(SystemSection.TAXONOMY), systemSections(false, setOf("taxonomy.write")))
        assertEquals(emptyList<SystemSection>(), systemSections(false, setOf("events.write")))
    }

    @Test fun staffManagementIsSuperAdminOnly() {
        assertFalse(SystemSection.STAFF in systemSections(false, setOf("admins.manage", "settings.write", "audit.read", "taxonomy.write")))
    }

    @Test fun previewCapsNamesAndCountsTheRest() {
        val (shown, more) = staffPreview(listOf("أ", "ب", "ج", "د", "هـ", "و"), List(6) { "u$it" }, max = 4)
        assertEquals(listOf("أ", "ب", "ج", "د"), shown)
        assertEquals(2, more)
    }

    @Test fun previewFallsBackForBlankNames() {
        val (shown, more) = staffPreview(listOf("", "سارة"), listOf("uid1", "uid2"))
        assertEquals(listOf("uid1", "سارة"), shown)
        assertEquals(0, more)
    }

    @Test fun maintenanceIsOffByDefault() {
        assertFalse(MaintenanceState().enabled)
    }

    @Test fun maintenanceBlocksOnlyWhenKnownOnAndNotStaff() {
        assertEquals(true, maintenanceBlocks(MaintenanceState(true), isStaff = false))
        assertEquals(false, maintenanceBlocks(MaintenanceState(true), isStaff = true))
        assertEquals(false, maintenanceBlocks(MaintenanceState(false), isStaff = false))
        assertEquals(false, maintenanceBlocks(null, isStaff = false)) // unknown never locks users out
    }

    @Test fun updateIsRequiredOnlyForAKnownHigherMinimum() {
        assertEquals(true, updateRequired(VersionPolicy(minUserVersionCode = 12), installedVersionCode = 11))
        assertEquals(false, updateRequired(VersionPolicy(minUserVersionCode = 12), installedVersionCode = 12))
        assertEquals(false, updateRequired(VersionPolicy(minUserVersionCode = 12), installedVersionCode = 40))
        assertEquals(false, updateRequired(VersionPolicy(), installedVersionCode = 1)) // no minimum set
        assertEquals(false, updateRequired(null, installedVersionCode = 1)) // unknown never locks users out
    }

    @Test fun versionsSectionFollowsSettingsWrite() {
        assertEquals(listOf(SystemSection.MAINTENANCE, SystemSection.VERSIONS), systemSections(false, setOf("settings.write")))
        assertFalse(SystemSection.VERSIONS in systemSections(false, setOf("audit.read", "taxonomy.write")))
    }

    @Test fun parseMinVersionAcceptsDigitsOnlyInRange() {
        assertEquals(12L, parseMinVersion("12"))
        assertEquals(12L, parseMinVersion("  12 "))
        assertEquals(0L, parseMinVersion("0"))
        assertEquals(25L, parseMinVersion("٢٥")) // Arabic-Indic digits
        assertEquals(MAX_VERSION_CODE, parseMinVersion("2100000000"))
        for (bad in listOf("", "  ", "abc", "-1", "1.5", "1e3", "2100000001", "12345678901", "1 2")) assertEquals(bad, null, parseMinVersion(bad))
    }

    @Test fun onlyARaiseNeedsConfirmation() {
        assertEquals(true, minVersionNeedsConfirm(3, 4))
        assertEquals(false, minVersionNeedsConfirm(3, 3))
        assertEquals(false, minVersionNeedsConfirm(3, 0))
    }
}
