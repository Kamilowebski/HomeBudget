package homebudget.data

import androidx.room.withTransaction
import homebudget.database.Record
import homebudget.domain.Budget
import homebudget.security.BackupCrypto
import java.io.*
import java.util.UUID
import org.json.JSONObject

class PortableBackup(private val repository: Repository) {
    suspend fun export(output: OutputStream, password: CharArray) {
        val dao = repository.db.records()
        val buffer = LimitedBuffer(BackupCrypto.MAX_PLAINTEXT)
        repository.db.withTransaction {
            val rows = dao.snapshot()
            require(rows.size <= MAX_ROWS)
            DataOutputStream(buffer).apply {
            writeInt(rows.size)
            rows.forEach { row ->
                writeUTF(row.budgetId)
                writeUTF(row.type)
                writeUTF(row.id)
                writeLong(row.revision)
                writeUTF(row.author)
                writeBoolean(row.deleted)
                writeBytesBounded(row.json.toByteArray(Charsets.UTF_8))
                val blob = if (!row.deleted && row.type in setOf("transaction", "receipt")) {
                    repository.attachment(row.budgetId, row.type, row.id)
                } else null
                writeBytesBounded(blob ?: byteArrayOf())
                blob?.fill(0)
            }
        }
        }
        val plain = buffer.toByteArray()
        try {
            output.write(BackupCrypto.encrypt(plain, password))
            output.flush()
        } finally { plain.fill(0); password.fill('\u0000') }
    }

    suspend fun restore(input: InputStream, password: CharArray) {
        val encrypted = LimitedBuffer(BackupCrypto.MAX_PLAINTEXT + BackupCrypto.OVERHEAD)
        input.copyTo(encrypted)
        val plain = try { BackupCrypto.decrypt(encrypted.toByteArray(), password) } finally { password.fill('\u0000') }
        try {
            val inputData = DataInputStream(ByteArrayInputStream(plain))
            val size = inputData.readInt()
            require(size in 1..MAX_ROWS)
            val records = List(size) {
                val budget = inputData.readUTF().also(::uuid)
                val type = inputData.readUTF()
                require(type in TYPES)
                val id = inputData.readUTF().also(::uuid)
                val revision = inputData.readLong().also { require(it in 1 until Long.MAX_VALUE / 2) }
                val author = inputData.readUTF().also(::uuid)
                val deleted = inputData.readBoolean()
                val json = inputData.readBytesBounded(256_000).toString(Charsets.UTF_8)
                val blob = inputData.readBytesBounded(Repository.BLOB_LIMIT).takeIf { it.isNotEmpty() }
                require(blob == null || (!deleted && type in setOf("receipt", "transaction")))
                var row = Record(budget, type, id, json, revision, author, deleted)
                if (deleted) require(json == "{}")
                else {
                    Repository.validate(Codec.decode(row))
                    if (type == "receipt" || type == "transaction") {
                        require(JSONObject(json).optBoolean("hasBlob") == (blob != null))
                    }
                    if (type == "budget") {
                        require(budget == id)
                        val value = Codec.decode(row) as Budget
                        row = row.copy(json = Codec.encode(value.copy(shared = false)).second.toString())
                    }
                }
                if (blob != null) {
                    row = row.copy(blob = repository.vault.sealBlob(blob, address(row)))
                    blob.fill(0)
                }
                row
            }
            require(inputData.read() == -1)
            require(records.distinctBy { Triple(it.budgetId, it.type, it.id) }.size == records.size)
            val budgets = records.filter { it.type == "budget" && !it.deleted }.map { it.id }.toSet()
            require(budgets.isNotEmpty() && records.all { it.budgetId in budgets })
            repository.db.withTransaction {
                val dao = repository.db.records()
                dao.clear()
                records.forEach { dao.put(it.copy(sequence = it.revision)) }
            }
        } finally { plain.fill(0) }
    }

    private fun address(record: Record) = "${record.budgetId}/${record.type}/${record.id}"
    private fun uuid(value: String) = require(UUID.fromString(value).toString() == value)
    private fun DataOutputStream.writeBytesBounded(bytes: ByteArray) {
        writeInt(bytes.size)
        write(bytes)
    }
    private fun DataInputStream.readBytesBounded(maximum: Int): ByteArray {
        val size = readInt()
        require(size in 0..maximum && size <= available())
        return ByteArray(size).also(::readFully)
    }

    private class LimitedBuffer(private val maximum: Int) : ByteArrayOutputStream() {
        override fun write(b: Int) { require(size() < maximum); super.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { require(len <= maximum - size()); super.write(b, off, len) }
    }

    companion object {
        private const val MAX_ROWS = 100_000
        private val TYPES = setOf("budget", "wallet", "category", "person", "transaction", "receipt", "goal", "saving", "schedule", "correction")
    }
}
