package com.gemmatoolkit.core.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [ClassNoteEntity::class, NoticeEntity::class],
    version = 2,
    exportSchema = false
)
abstract class ToolkitDatabase : RoomDatabase() {
    abstract fun classNoteDao(): ClassNoteDao
    abstract fun noticeDao(): NoticeDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `notices` (
                `id` TEXT NOT NULL,
                `createdAtMs` INTEGER NOT NULL,
                `photoPath` TEXT NOT NULL,
                `event` TEXT NOT NULL,
                `date` TEXT NOT NULL,
                `time` TEXT NOT NULL,
                `venue` TEXT NOT NULL,
                `fee` TEXT NOT NULL,
                `deadline` TEXT NOT NULL,
                `unclearFieldsCsv` TEXT NOT NULL,
                `engineLabel` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ToolkitDatabase {
        return Room.databaseBuilder(
            context,
            ToolkitDatabase::class.java,
            "gemma_toolkit.db"
        )
            .addMigrations(MIGRATION_1_2)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    @Provides
    fun provideClassNoteDao(db: ToolkitDatabase): ClassNoteDao = db.classNoteDao()

    @Provides
    fun provideNoticeDao(db: ToolkitDatabase): NoticeDao = db.noticeDao()
}
