package homebudget.data

import homebudget.database.Record
import homebudget.network.Channel
import homebudget.domain.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
    pairs.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
}
internal fun JSONObject.str(key: String): String? = if (isNull(key)) null else getString(key)
internal fun JSONObject.num(key: String): Long? = if (isNull(key)) null else integer(key)
internal fun JSONObject.integer(key: String): Long {
    val value = get(key)
    require(value is Int || value is Long)
    return (value as Number).toLong()
}
internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }

internal object Codec {
    fun type(value: Any): String = when (value) {
        is Budget -> "budget"
        is Wallet -> "wallet"
        is Category -> "category"
        is Person -> "person"
        is Transaction -> "transaction"
        is Receipt -> "receipt"
        is Goal -> "goal"
        is Saving -> "saving"
        is Schedule -> "schedule"
        is Correction -> "correction"
        else -> error("Unknown entity")
    }

    fun encode(value: Any): Pair<String, JSONObject> = when (value) {
        is Budget -> value.id to obj("name" to value.name, "shared" to value.shared, "limit" to value.limit)
        is Wallet -> value.id to obj("name" to value.name, "type" to value.type.name)
        is Category -> value.id to obj("name" to value.name, "icon" to value.icon, "color" to value.color, "parent" to value.parent, "limit" to value.limit)
        is Person -> value.id to obj("name" to value.name)
        is Goal -> value.id to obj("name" to value.name, "target" to value.target, "saved" to value.saved)
        is Saving -> value.id to obj("goal" to value.goalId, "day" to value.day.toString(), "amount" to value.amount)
        is Schedule -> value.id to obj("name" to value.name, "amount" to value.amount, "next" to value.next.toString(), "type" to value.type.name,
            "wallet" to value.wallet, "category" to value.category, "interval" to value.intervalMonths, "anchor" to value.anchorDay)
        is Transaction -> value.id to obj("kind" to value.kind.name, "amount" to value.amount, "day" to value.day.toString(),
            "name" to value.name, "wallet" to value.wallet, "destination" to value.destination, "category" to value.category,
            "person" to value.person, "note" to value.note, "receipt" to value.receipt, "hasBlob" to (value.attachment != null))
        is Receipt -> value.id to obj("store" to value.store, "day" to value.day?.toString(), "time" to value.time, "number" to value.number,
            "nip" to value.nip, "payment" to value.payment, "total" to value.total, "hasBlob" to (value.image != null),
            "confirmedDuplicate" to value.duplicateConfirmed, "items" to JSONArray(value.items.map { obj("name" to it.name, "quantity" to it.quantity, "unit" to it.unitPrice,
                "discount" to it.discount, "total" to it.total, "category" to it.category) }))
        is Correction -> value.id to obj("product" to value.product, "category" to value.category)
        else -> error("Unknown entity")
    }

    fun decode(record: Record): Any {
        val id = record.id
        val p = JSONObject(Channel.checkedJson(record.json))
        fun s(k: String) = p.getString(k)
        return when (record.type) {
            "budget" -> Budget(id, s("name"), p.getBoolean("shared"), p.integer("limit"))
            "wallet" -> Wallet(id, s("name"), WalletType.valueOf(s("type")))
            "category" -> Category(id, s("name"), s("icon"), Math.toIntExact(p.integer("color")), p.str("parent"), p.integer("limit"))
            "person" -> Person(id, s("name"))
            "goal" -> Goal(id, s("name"), p.integer("target"), p.integer("saved"))
            "saving" -> Saving(id, s("goal"), LocalDate.parse(s("day")), p.integer("amount"))
            "schedule" -> Schedule(id, s("name"), p.integer("amount"), LocalDate.parse(s("next")), ScheduleType.valueOf(s("type")),
                s("wallet"), p.str("category"), Math.toIntExact(p.integer("interval")), Math.toIntExact(p.integer("anchor")))
            "transaction" -> Transaction(id, Kind.valueOf(s("kind")), p.integer("amount"), LocalDate.parse(s("day")), s("name"),
                s("wallet"), p.str("destination"), p.str("category"), p.str("person"), s("note"), p.str("receipt"))
            "receipt" -> Receipt(id, p.str("store"), p.str("day")?.let(LocalDate::parse), p.str("time"), p.str("number"),
                p.str("nip"), p.str("payment"), p.num("total"), p.getJSONArray("items").objects().map {
                    ReceiptItem(it.getString("name"), it.str("quantity"), it.num("unit"), it.num("discount"), it.num("total"), it.str("category"))
                }, duplicateConfirmed = p.optBoolean("confirmedDuplicate"))
            "correction" -> Correction(id, s("product"), s("category"))
            else -> error("Unknown record type")
        }
    }
}

internal data class Correction(val id: String, val product: String, val category: String)
