package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardLogicTest {
    @Test fun superAdminSeesAllCardsInOrder() {
        assertEquals(listOf(DashboardCard.PENDING, DashboardCard.REPORTS, DashboardCard.USERS, DashboardCard.EVENTS), visibleDashboardCards { true })
    }

    @Test fun moderatorWithoutReportsPermissionDoesNotSeeReports() {
        val out = visibleDashboardCards { it == "experiences.moderate" }
        assertEquals(listOf(DashboardCard.PENDING, DashboardCard.USERS, DashboardCard.EVENTS), out)
    }

    @Test fun roleWithNoRelevantPermissionKeepsOnlyOpenCards() {
        assertEquals(listOf(DashboardCard.USERS, DashboardCard.EVENTS), visibleDashboardCards { false })
    }

    @Test fun unloadedCounterShowsDashNotZero() {
        assertEquals("–", countText(null))
        assertEquals("0", countText(0))
        assertEquals("42", countText(42))
    }
}
