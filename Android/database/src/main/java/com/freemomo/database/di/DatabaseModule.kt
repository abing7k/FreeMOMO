package com.freemomo.database.di

import android.content.Context
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.dao.CollectionDao
import com.freemomo.database.dao.MemoryDao
import com.freemomo.database.dao.StudyRecordDao
import com.freemomo.database.dao.SystemMetaDao
import com.freemomo.database.dao.WordDao
import com.freemomo.database.dao.WordbookDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): FreeMomoDatabase =
        FreeMomoDatabase.build(context)

    @Provides
    fun provideWordDao(db: FreeMomoDatabase): WordDao = db.wordDao()

    @Provides
    fun provideWordbookDao(db: FreeMomoDatabase): WordbookDao = db.wordbookDao()

    @Provides
    fun provideMemoryDao(db: FreeMomoDatabase): MemoryDao = db.memoryDao()

    @Provides
    fun provideStudyRecordDao(db: FreeMomoDatabase): StudyRecordDao = db.studyRecordDao()

    @Provides
    fun provideCollectionDao(db: FreeMomoDatabase): CollectionDao = db.collectionDao()

    @Provides
    fun provideSystemMetaDao(db: FreeMomoDatabase): SystemMetaDao = db.systemMetaDao()
}
