package homebudget.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import homebudget.data.*
import homebudget.database.BudgetDatabase
import homebudget.database.useDatabase
import homebudget.domain.*
import homebudget.security.Vault
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun db(name: String, key: ByteArray) = BudgetDatabase.open(context, key, name)

    @Test fun encryptedDatabaseAndPortableBackupRoundTrip() = runBlocking {
        val vault = Vault(context)
        val key = Vault.randomBytes(32)
        val name = "test-${newId()}.db"
        val destination = "restore-${newId()}.db"
        try {
            val output = ByteArrayOutputStream()
            var budget = ""
            db(name, key).useDatabase { storage ->
                val repo = Repository(storage, vault, newId())
                budget = repo.createBudget("Test", false)
                val wallet = repo.observe(budget).first().wallets.single()
                val item = Receipt(day = LocalDate.parse("2025-01-31"), total = 1145L, store = "Market", image = byteArrayOf(2, 3, 5))
                repo.saveReceipt(budget, item, wallet.id, null, false)
                assertEquals(1145L, Finance.totals(repo.observe(budget).first().transactions).expense)
                assertArrayEquals(item.image, repo.attachment(budget, "receipt", item.id))
                val duplicate = runCatching { repo.saveReceipt(budget, item.copy(id = newId()), wallet.id, null, false) }.exceptionOrNull()
                assertTrue(duplicate is DuplicateReceipt)
                PortableBackup(repo).export(output, "tested-password".toCharArray())
            }
            val header = context.getDatabasePath(name).inputStream().use { ByteArray(16).also { bytes -> check(it.read(bytes) == 16) } }
            assertFalse(header.toString(Charsets.US_ASCII).startsWith("SQLite format 3"))
            db(name, Vault.randomBytes(32)).useDatabase { wrong ->
                assertTrue(runCatching { wrong.records().snapshot() }.isFailure)
            }
            db(destination, Vault.randomBytes(32)).useDatabase { storage ->
                val repo = Repository(storage, vault, newId())
                val backup = PortableBackup(repo)
                val corrupted = output.toByteArray().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
                assertTrue(runCatching { backup.restore(corrupted.inputStream(), "tested-password".toCharArray()) }.isFailure)
                assertTrue(storage.records().snapshot().isEmpty())
                backup.restore(output.toByteArray().inputStream(), "tested-password".toCharArray())
                val ledger = repo.observe(budget).first()
                assertEquals(1145L, Finance.totals(ledger.transactions).expense)
                val receipt = ledger.receipts.single()
                assertArrayEquals(byteArrayOf(2, 3, 5), repo.attachment(budget, "receipt", receipt.id))
                repo.deleteReceipt(budget, receipt.id)
                assertTrue(repo.observe(budget).first().transactions.isEmpty())
            }
        } finally {
            context.deleteDatabase(name)
            context.deleteDatabase(destination)
        }
    }

    @Test fun deltaRespectsRolesAndPrivateBoundaries() = runBlocking {
        val a = "owner-${newId()}.db"
        val b = "peer-${newId()}.db"
        val vault = Vault(context)
        try {
            db(a, Vault.randomBytes(32)).useDatabase { host ->
                db(b, Vault.randomBytes(32)).useDatabase { guest ->
                    val owner = Repository(host, vault, newId())
                    val member = Repository(guest, vault, newId())
                    val shared = owner.createBudget("Wspólny", true)
                    val private = owner.createBudget("Prywatny", false)
                    val server = Replication(owner)
                    val client = Replication(member)
                    assertTrue(runCatching { server.delta(private, 0, true) }.isFailure)
                    val initial = server.delta(shared, 0, true)
                    client.apply(shared, initial.rows, Role.OWNER)
                    assertEquals(1, member.observe(shared).first().wallets.size)
                    assertEquals(0, server.delta(shared, initial.cursor, true).rows.length())
                    val wallet = member.observe(shared).first().wallets.single()
                    val tx = Transaction(newId(), Kind.EXPENSE, 300, LocalDate.now(), "Test", wallet.id)
                    member.save(shared, tx)
                    val changes = client.delta(shared, 0, false)
                    assertTrue(runCatching { server.apply(shared, changes.rows, Role.VIEWER, member.author) }.isFailure)
                    assertTrue(runCatching { server.apply(shared, changes.rows, Role.MEMBER, member.author) { false } }.isFailure)
                    repeat(2) { server.apply(shared, changes.rows, Role.MEMBER, member.author) }
                    assertEquals(1, owner.observe(shared).first().transactions.size)
                    member.deleteTransaction(shared, tx.id)
                    server.apply(shared, client.delta(shared, changes.cursor, false).rows, Role.MEMBER, member.author)
                    assertTrue(owner.observe(shared).first().transactions.isEmpty())
                }
            }
        } finally {
            context.deleteDatabase(a)
            context.deleteDatabase(b)
        }
    }
}
