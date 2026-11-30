package homebudget.sync

import homebudget.domain.Role
import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun conflictsAreDeterministicAcrossDeliveryOrders() {
        val candidates = listOf(Version(4, "a", false), Version(4, "b", false), Version(4, "a", true))
        assertEquals(candidates.last(), candidates.maxOrNull())
        assertEquals(candidates.maxOrNull(), candidates.reversed().maxOrNull())
        assertTrue(Version(5, "a", false) > candidates.last())
    }

    @Test fun roleEnforcementRejectsViewerWritesAndMemberBudgetSettings() {
        assertFalse(Rules.allows(Role.VIEWER, "transaction"))
        assertFalse(Rules.allows(Role.MEMBER, "budget"))
        assertTrue(Rules.allows(Role.MEMBER, "receipt"))
        assertTrue(Rules.allows(Role.OWNER, "budget"))
        assertFalse(Rules.allows(Role.OWNER, "unknown"))
    }
}
