package com.umar.tailly.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

/*
 * Phase 0 only proves that Room's code generator (KSP) works with our toolchain.
 * Phase 3 replaces this with the full schema: accounts, categories, people,
 * transactions, debts, installments, task lists and tasks.
 */

/** @Entity = one table. Each property = one column. */
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Money is stored in paisa (Rs 1 = 100 paisa) as a whole number, never as a decimal. */
    val openingBalancePaisa: Long,
)

/** @Dao = Data Access Object: the SQL queries we're allowed to run on a table. */
@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY id")
    suspend fun getAll(): List<AccountEntity>
}

@Database(entities = [AccountEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
}
