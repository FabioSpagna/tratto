package it.tratto.notes.core.database

import androidx.room.Dao
import androidx.room.Transaction

/** Runs several DAO calls atomically (data + change_log outbox in the same transaction). */
@Dao
abstract class TransactionDao {
    @Transaction
    open suspend fun <T> inTransaction(block: suspend () -> T): T = block()
}
