package homebudget.database

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Entity(tableName = "records", primaryKeys = ["budgetId", "type", "id"],
    indices = [Index(value = ["budgetId", "type", "deleted"]), Index(value = ["budgetId", "revision"]), Index(value = ["budgetId", "sequence"]), Index(value = ["budgetId", "author", "revision"])])
data class Record(
    val budgetId: String, val type: String, val id: String, val json: String,
    val revision: Long, val author: String, val deleted: Boolean = false,
    val blob: ByteArray? = null, val sequence: Long = revision
)

@Dao
interface Records {
    @Query("SELECT * FROM records WHERE deleted = 0 AND type = 'budget'")
    fun budgets(): Flow<List<Record>>

    @Query("SELECT budgetId, type, id, json, revision, author, deleted, NULL AS blob, sequence FROM records WHERE budgetId = :budget AND deleted = 0")
    fun watch(budget: String): Flow<List<Record>>

    @Query("SELECT * FROM records WHERE budgetId = :budget AND type = :type AND id = :id")
    suspend fun get(budget: String, type: String, id: String): Record?

    @Query("SELECT MAX(revision) FROM records WHERE budgetId = :budget")
    suspend fun lastRevision(budget: String): Long?

    @Query("SELECT budgetId, type, id, json, revision, author, deleted, NULL AS blob, sequence FROM records ORDER BY budgetId, type, id")
    suspend fun snapshot(): List<Record>
    @Query("SELECT MAX(sequence) FROM records WHERE budgetId = :budget")
    suspend fun lastSequence(budget: String): Long?

    @Query("SELECT budgetId, type, id, json, revision, author, deleted, NULL AS blob, sequence FROM records WHERE budgetId = :budget AND sequence > :after ORDER BY sequence, type, id LIMIT 500")
    suspend fun delta(budget: String, after: Long): List<Record>

    @Query("SELECT budgetId, type, id, json, revision, author, deleted, NULL AS blob, sequence FROM records WHERE budgetId = :budget AND author = :author AND revision > :after ORDER BY revision, type, id LIMIT 500")
    suspend fun outgoing(budget: String, author: String, after: Long): List<Record>
    @Query("SELECT budgetId, type, id, json, revision, author, deleted, NULL AS blob, sequence FROM records WHERE budgetId = :budget AND type = :type AND deleted = 0")
    suspend fun active(budget: String, type: String): List<Record>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(record: Record)

    @Query("DELETE FROM records")
    suspend fun clear()
}

@Database(entities = [Record::class], version = 2, exportSchema = true)
abstract class BudgetDatabase : RoomDatabase() {
    abstract fun records(): Records

    companion object {
        private val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_records_budgetId_sequence ON records (budgetId, sequence)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_records_budgetId_author_revision ON records (budgetId, author, revision)")
            }
        }

        fun open(context: Context, key: ByteArray, name: String = "homebudget.db"): BudgetDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, BudgetDatabase::class.java, name)
                .addMigrations(migration1To2)
                .openHelperFactory(SupportOpenHelperFactory(key.copyOf()))
                .enableMultiInstanceInvalidation()
                .build()
        }
    }
}

inline fun <T> BudgetDatabase.useDatabase(action: (BudgetDatabase) -> T): T =
    try { action(this) } finally { close() }
