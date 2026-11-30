package homebudget.app

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import homebudget.database.BudgetDatabase
import homebudget.database.useDatabase
import homebudget.domain.newId
import homebudget.security.Vault
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test fun encryptedV1OpensWithV2AndRetainsRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-${newId()}.db"
        val key = Vault.randomBytes(32)
        val id = newId()
        System.loadLibrary("sqlcipher")
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("""CREATE TABLE records (budgetId TEXT NOT NULL, type TEXT NOT NULL, id TEXT NOT NULL, json TEXT NOT NULL,
                        revision INTEGER NOT NULL, author TEXT NOT NULL, deleted INTEGER NOT NULL, blob BLOB,
                        sequence INTEGER NOT NULL, PRIMARY KEY(budgetId, type, id))""")
                    db.execSQL("CREATE INDEX index_records_budgetId_type_deleted ON records (budgetId, type, deleted)")
                    db.execSQL("CREATE INDEX index_records_budgetId_revision ON records (budgetId, revision)")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        try {
            SupportOpenHelperFactory(key.copyOf()).create(configuration).use {
                it.writableDatabase.execSQL("INSERT INTO records VALUES (?, 'budget', ?, ?, 1, ?, 0, NULL, 1)",
                    arrayOf(id, id, """{"name":"V1","shared":false,"limit":0}""", newId()))
            }
            BudgetDatabase.open(context, key, name).useDatabase { database ->
                assertEquals(id, database.records().snapshot().single().id)
                assertEquals(2, database.openHelper.writableDatabase.version)
            }
        } finally {
            context.deleteDatabase(name)
            key.fill(0)
        }
    }
}
