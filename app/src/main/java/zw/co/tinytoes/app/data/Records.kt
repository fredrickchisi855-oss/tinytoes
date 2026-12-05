package zw.co.tinytoes.app.data

import androidx.room.*

@Entity(tableName = "learners")
data class Learner(@PrimaryKey val id: String, val fullName: String, val groupName: String, val guardian: String, val termFeeCents: Long)

@Entity(tableName = "receipts", indices = [Index(value = ["receiptNumber"], unique = true)])
data class Receipt(@PrimaryKey val id: String, val receiptNumber: String, val date: String, val learnerId: String?, val receivedFrom: String, val amountCents: Long, val purpose: String, val signature: String, val synced: Boolean = false)

@Dao
interface LearnerDao {
    @Query("SELECT * FROM learners ORDER BY fullName") suspend fun all(): List<Learner>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(item: Learner)
    @Query("DELETE FROM learners WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts ORDER BY date DESC, receiptNumber DESC") suspend fun all(): List<Receipt>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun save(item: Receipt)
    @Query("SELECT MAX(CAST(receiptNumber AS INTEGER)) FROM receipts") suspend fun highestNumber(): Int?
}

@Database(entities = [Learner::class, Receipt::class], version = 1, exportSchema = true)
abstract class TinyToesDatabase : RoomDatabase() {
    abstract fun learnerDao(): LearnerDao
    abstract fun receiptDao(): ReceiptDao
}
