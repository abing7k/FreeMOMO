package com.freemomo.data.di

import com.freemomo.algorithm.MemoryEngine
import com.freemomo.algorithm.adapter.SspMmcMemoryEngine
import com.freemomo.data.repository.SettingsRepositoryImpl
import com.freemomo.data.repository.StudyAndStatisticsRepositoryImpl
import com.freemomo.data.repository.WordbookRepositoryImpl
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.domain.repository.StatisticsRepository
import com.freemomo.domain.repository.StudyRepository
import com.freemomo.domain.repository.WordbookRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindingsModule {

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindWordbookRepository(impl: WordbookRepositoryImpl): WordbookRepository

    @Binds
    @Singleton
    abstract fun bindStudyRepository(impl: StudyAndStatisticsRepositoryImpl): StudyRepository

    @Binds
    @Singleton
    abstract fun bindStatisticsRepository(impl: StudyAndStatisticsRepositoryImpl): StatisticsRepository

    companion object {
        @Provides
        @Singleton
        fun provideSspMmcMemoryEngine(): SspMmcMemoryEngine = SspMmcMemoryEngine()

        @Provides
        @Singleton
        fun provideMemoryEngine(impl: SspMmcMemoryEngine): MemoryEngine = impl
    }
}
