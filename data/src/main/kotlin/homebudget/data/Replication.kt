package homebudget.data

import android.util.Base64
import androidx.room.withTransaction
import homebudget.database.Record
import homebudget.domain.*
import homebudget.domain.Role
import homebudget.sync.Rules
import homebudget.sync.Version
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Delta(val rows: JSONArray, val cursor: Long)

class Replication(private val repository: Repository) {
    private val dao = repository.db.records()

    suspend fun mayJoin(budget: String, previouslyBound: Boolean): Boolean {
        val local = dao.get(budget, "budget", budget) ?: return true
        return previouslyBound && !local.deleted && (Codec.decode(local) as Budget).shared
    }

    suspend fun delta(budget: String, after: Long, owner: Boolean): Delta = repository.db.withTransaction {
        require(after in 0 until Long.MAX_VALUE / 2)
        val budgetRow = requireNotNull(dao.get(budget, "budget", budget))
        require(!budgetRow.deleted && (Codec.decode(budgetRow) as Budget).shared)
        val rows = if (owner) dao.delta(budget, after) else dao.outgoing(budget, repository.author, after)
        val array = JSONArray()
        var cursor = after
        var size = 0
        for (row in rows) {
            val blob = if (!row.deleted && row.type in setOf("transaction", "receipt")) {
                repository.attachment(budget, row.type, row.id)
            } else null
            val json = obj("type" to row.type, "id" to row.id, "json" to row.json, "rev" to row.revision,
                "author" to row.author, "deleted" to row.deleted, "blob" to blob?.let { Base64.encodeToString(it, Base64.NO_WRAP) })
            blob?.fill(0)
            size += json.toString().toByteArray().size
            if (size > 9_000_000) break
            array.put(json)
            cursor = if (owner) row.sequence else row.revision
        }
        Delta(array, cursor)
    }

    suspend fun apply(budget: String, rows: JSONArray, role: Role, peerAuthor: String? = null, approved: () -> Boolean = { true }) {
        uuid(budget)
        require(rows.length() <= 500)
        repository.db.withTransaction {
            check(approved())
            val existing = dao.get(budget, "budget", budget)
            if (role != Role.OWNER || existing != null) {
                require(existing != null && !existing.deleted && (Codec.decode(existing) as Budget).shared)
            }
            var next = dao.lastSequence(budget) ?: 0
            val seen = mutableSetOf<Pair<String, String>>()
            val edits = mutableListOf<Any>()
            rows.objects().forEach { wire ->
                check(approved())
                val type = wire.getString("type")
                val id = wire.getString("id").also(::uuid)
                require(Rules.allows(role, type) && seen.add(type to id))
                require(type != "budget" || id == budget)
                val author = wire.getString("author").also(::uuid)
                require(peerAuthor == null || peerAuthor == author)
                val revision = wire.integer("rev")
                require(revision in 1 until Long.MAX_VALUE / 2)
                if (peerAuthor != null) require(revision <= (dao.lastRevision(budget) ?: 0) + 10_000)
                val raw = wire.getString("json")
                require(raw.length <= 192_000)
                val deleted = wire.getBoolean("deleted")
                val encoded = wire.str("blob")
                require(encoded == null || encoded.length <= 2_000_000 && type in setOf("transaction", "receipt"))
                if (deleted) require(raw == "{}" && encoded == null && type in setOf("transaction", "receipt", "schedule"))
                var row = Record(budget, type, id, raw, revision, author, deleted)
                var decoded: Any? = null
                if (!deleted) {
                    val value = Codec.decode(row)
                    Repository.validate(value)
                    if (value is Budget) require(value.shared)
                    decoded = value
                    if (type in setOf("transaction", "receipt")) require(JSONObject(raw).optBoolean("hasBlob") == (encoded != null))
                }
                val old = dao.get(budget, type, id)
                if (old != null && Version(revision, author, deleted) <= Version(old.revision, old.author, old.deleted)) return@forEach
                decoded?.let(edits::add)
                if (encoded != null) {
                    val blob = Base64.decode(encoded, Base64.NO_WRAP)
                    require(blob.size in 1..Repository.BLOB_LIMIT)
                    row = row.copy(blob = repository.vault.sealBlob(blob, address(row)))
                    blob.fill(0)
                }
                next = Math.addExact(next, 1)
                dao.put(row.copy(sequence = next))
            }
            if (role == Role.MEMBER) {
                suspend fun exists(type: String, id: String?) {
                    if (id != null) require(dao.get(budget, type, id)?.deleted == false)
                }
                for (value in edits) when (value) {
                    is Transaction -> {
                        exists("wallet", value.wallet); exists("wallet", value.destination)
                        exists("category", value.category); exists("person", value.person)
                        // A receipt with a photo may arrive in a later bounded chunk.
                        if (value.receipt != null) require(value.id == stableId("${value.receipt}/${value.category.orEmpty()}"))
                    }
                    is Receipt -> value.items.forEach { exists("category", it.category) }
                    is Schedule -> { exists("wallet", value.wallet); exists("category", value.category) }
                    is Saving -> exists("goal", value.goalId)
                    is Correction -> exists("category", value.category)
                    is Category -> {
                        val visited = mutableSetOf(value.id)
                        var parent = value.parent
                        while (parent != null) {
                            require(visited.add(parent))
                            val row = requireNotNull(dao.get(budget, "category", parent))
                            require(!row.deleted)
                            parent = (Codec.decode(row) as Category).parent
                        }
                    }
                }
            }
            require(dao.get(budget, "budget", budget) != null)
            check(approved())
        }
    }

    private fun uuid(value: String) = require(UUID.fromString(value).toString() == value)
    private fun address(row: Record) = "${row.budgetId}/${row.type}/${row.id}"
}
