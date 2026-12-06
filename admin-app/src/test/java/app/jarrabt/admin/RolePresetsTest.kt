package app.jarrabt.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RolePresetsTest {
    @Test fun everyAssignableRoleHasAPresetAndViceVersa() {
        assertEquals(ASSIGNABLE_ROLES.toSet(), ROLE_PRESETS.keys)
    }

    @Test fun presetsOnlyUseAssignablePermissions() {
        for ((role, perms) in ROLE_PRESETS) {
            assertTrue("$role has no permissions", perms.isNotEmpty())
            assertEquals("$role repeats a permission", perms.size, perms.toSet().size)
            for (p in perms) assertTrue("$role: $p", p in ASSIGNABLE_PERMS)
            assertFalse("$role must not hold admins.manage", "admins.manage" in perms)
        }
    }
}
