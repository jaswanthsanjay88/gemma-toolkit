package com.gemmatoolkit.core.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [ClassNoteEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ToolkitDatabase : RoomDatabase() {
    abstract fun classNoteDao(): ClassNoteDao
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
        ).fallbackToDestructiveMigration(dropAllTables = true).build()
    }

    @Provides
    fun provideClassNoteDao(db: ToolkitDatabase): ClassNoteDao = db.classNoteDao()
}
