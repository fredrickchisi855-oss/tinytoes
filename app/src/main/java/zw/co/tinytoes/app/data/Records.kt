package zw.co.tinytoes.app.data

import androidx.room.*
import androidx.room.migration.Migration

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

@Database(entities = [Learner::class, Receipt::class, SchoolSettings::class], version = 2, exportSchema = true)
abstract class TinyToesDatabase : RoomDatabase() {
    abstract fun learnerDao(): LearnerDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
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
    }
}