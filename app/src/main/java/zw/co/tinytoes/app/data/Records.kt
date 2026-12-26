package zw.co.tinytoes.app.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "learners")
data class Learner(
    @PrimaryKey val id: String,
    val fullName: String,
    val groupName: String,
    val guardian: String,
    val termFeeCents: Long
)

@Entity(tableName = "receipts", indices = [Index(value = ["receiptNumber"], unique = true)])
data class Receipt(
    @PrimaryKey val id: String,
    val receiptNumber: String,
    val date: String,
    val learnerId: String?,
    val receivedFrom: String,
    val amountCents: Long,
    val purpose: String,
    val signature: String,
    val synced: Boolean = false,
    val dollars: Int = 0,
    val cents: Int = 0,
    val sumWords: String = ""
)

@Entity(tableName = "school_settings")
data class SchoolSettings(
    @PrimaryKey val id: Int = 1,
    val schoolName: String = "Tiny Toes Daycare & Pre-School",
    val tagline: String = "\"Where Little Minds Grow\"",
    val address1: String = "Amalinda Road",
    val address2: String = "Stoneridge Park,Harare",
    val phone: String = "+263 784 833 673",
    val email: String = "efc263@gmail.com",
    val nextReceiptNo: String = "0328"
)

/** Server-owned records cached locally for offline viewing. */
@Entity(tableName = "server_records", primaryKeys = ["entityType", "recordId"], indices = [Index("branchId")])
data class CachedServerRecord(
    val entityType: String,
    val recordId: String,
    val branchId: String?,
    val dataJson: String,
    val revision: Int,
    val updatedAt: String,
    val deletedAt: String?
)

/** Durable write-ahead queue. opId is stable across retries for server idempotency. */
@Entity(tableName = "sync_outbox", indices = [Index(value = ["createdAt"])])
data class PendingOperation(
    @PrimaryKey val opId: String,
    val entityType: String,
    val recordId: String,
    val branchId: String?,
    val action: String,
    val dataJson: String,
    val createdAt: String
)

@Dao
interface LearnerDao {
    @Query("SELECT * FROM learners ORDER BY fullName") suspend fun all(): List<Learner>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(item: Learner)
    @Query("DELETE FROM learners WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts ORDER BY date DESC, CAST(receiptNumber AS INTEGER) DESC") suspend fun all(): List<Receipt>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun save(item: Receipt)
    @Query("DELETE FROM receipts WHERE id = :id") suspend fun delete(id: String)
    @Query("SELECT MAX(CAST(receiptNumber AS INTEGER)) FROM receipts") suspend fun highestNumber(): Int?
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM school_settings WHERE id = 1") suspend fun get(): SchoolSettings?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(item: SchoolSettings)
}

@Dao
interface ServerRecordDao {
    @Query("SELECT * FROM server_records WHERE deletedAt IS NULL ORDER BY entityType, recordId")
    suspend fun activeRecords(): List<CachedServerRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAll(records: List<CachedServerRecord>)

    @Query("SELECT * FROM server_records WHERE entityType = :type AND recordId = :id")
    suspend fun find(type: String, id: String): CachedServerRecord?
}

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(operation: PendingOperation)

    @Query("SELECT * FROM sync_outbox ORDER BY createdAt LIMIT :limit")
    suspend fun pending(limit: Int = 200): List<PendingOperation>

    @Query("DELETE FROM sync_outbox WHERE opId IN (:opIds)")
    suspend fun remove(opIds: List<String>)

    @Query("SELECT COUNT(*) FROM sync_outbox")
    suspend fun count(): Int
}

@Database(
    entities = [Learner::class, Receipt::class, SchoolSettings::class, CachedServerRecord::class, PendingOperation::class],
    version = 3,
    exportSchema = true
)
abstract class TinyToesDatabase : RoomDatabase() {
    abstract fun learnerDao(): LearnerDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun settingsDao(): SettingsDao
    abstract fun serverRecordDao(): ServerRecordDao
    abstract fun outboxDao(): OutboxDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipts ADD COLUMN dollars INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE receipts ADD COLUMN cents INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE receipts ADD COLUMN sumWords TEXT NOT NULL DEFAULT ''")
                db.execSQL("""CREATE TABLE IF NOT EXISTS school_settings (
                    id INTEGER NOT NULL PRIMARY KEY,
                    schoolName TEXT NOT NULL,
                    tagline TEXT NOT NULL,
                    address1 TEXT NOT NULL,
                    address2 TEXT NOT NULL,
                    phone TEXT NOT NULL,
                    email TEXT NOT NULL,
                    nextReceiptNo TEXT NOT NULL
                )""")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS server_records (
                    entityType TEXT NOT NULL,
                    recordId TEXT NOT NULL,
                    branchId TEXT,
                    dataJson TEXT NOT NULL,
                    revision INTEGER NOT NULL,
                    updatedAt TEXT NOT NULL,
                    deletedAt TEXT,
                    PRIMARY KEY(entityType, recordId)
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_server_records_branchId ON server_records(branchId)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS sync_outbox (
                    opId TEXT NOT NULL PRIMARY KEY,
                    entityType TEXT NOT NULL,
                    recordId TEXT NOT NULL,
                    branchId TEXT,
                    action TEXT NOT NULL,
                    dataJson TEXT NOT NULL,
                    createdAt TEXT NOT NULL
                )""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_outbox_createdAt ON sync_outbox(createdAt)")
            }
        }

        @Volatile private var INSTANCE: TinyToesDatabase? = null

        fun get(context: android.content.Context): TinyToesDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: androidx.room.Room.databaseBuilder(
                    context.applicationContext,
                    TinyToesDatabase::class.java,
                    "tinytoes-native.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }
    }
}
