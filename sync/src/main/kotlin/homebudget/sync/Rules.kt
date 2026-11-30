package homebudget.sync

import homebudget.domain.Role

data class Version(val revision: Long, val author: String, val deleted: Boolean) : Comparable<Version> {
    override fun compareTo(other: Version): Int =
        compareValuesBy(this, other, Version::revision, Version::deleted, Version::author)
}

object Rules {
    private val memberTypes = setOf("transaction", "wallet", "category", "person", "receipt", "correction", "goal", "saving", "schedule")
    fun allows(role: Role, type: String): Boolean = when (role) {
        Role.OWNER -> type in memberTypes || type == "budget"
        Role.MEMBER -> type in memberTypes
        Role.VIEWER -> false
    }
}
