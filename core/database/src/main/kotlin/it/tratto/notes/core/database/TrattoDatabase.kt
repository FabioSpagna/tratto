package it.tratto.notes.core.database

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Every schema change: bump [version], keep the exported schema in `schemas/`, add a migration and its test
 * (skill room-migration). Never use destructive migrations.
 */
@Database(
    entities = [
        NotebookEntity::class, PageEntity::class, StrokeEntity::class, ChangeLogEntity::class, MetaEntity::class,
        TextBoxEntity::class, RecognizedSegmentEntity::class, SegmentFtsEntity::class, PageIndexStateEntity::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), // v2: text boxes, recognized segments, FTS index
        AutoMigration(from = 2, to = 3), // v3: text box doubts and source strokes
    ],
)
abstract class TrattoDatabase : RoomDatabase() {
    abstract fun textBoxDao(): TextBoxDao
    abstract fun recognitionDao(): RecognitionDao
    abstract fun notebookDao(): NotebookDao
    abstract fun pageDao(): PageDao
    abstract fun strokeDao(): StrokeDao
    abstract fun changeLogDao(): ChangeLogDao
    abstract fun metaDao(): MetaDao
    abstract fun transactionDao(): TransactionDao

    companion object {
        const val NAME = "tratto.db"
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): TrattoDatabase =
        Room.databaseBuilder(context, TrattoDatabase::class.java, TrattoDatabase.NAME).build()

    @Provides fun notebookDao(db: TrattoDatabase) = db.notebookDao()
    @Provides fun pageDao(db: TrattoDatabase) = db.pageDao()
    @Provides fun strokeDao(db: TrattoDatabase) = db.strokeDao()
    @Provides fun changeLogDao(db: TrattoDatabase) = db.changeLogDao()
    @Provides fun metaDao(db: TrattoDatabase) = db.metaDao()
    @Provides fun transactionDao(db: TrattoDatabase) = db.transactionDao()
    @Provides fun textBoxDao(db: TrattoDatabase) = db.textBoxDao()
    @Provides fun recognitionDao(db: TrattoDatabase) = db.recognitionDao()
}
