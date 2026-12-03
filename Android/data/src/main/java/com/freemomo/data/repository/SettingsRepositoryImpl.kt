package com.freemomo.data.repository

import android.content.Context
import androidx.room.withTransaction
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.data.mapper.EntityMappers.toDomain
import com.freemomo.data.mapper.EntityMappers.toEntity
import com.freemomo.database.FreeMomoDatabase
import com.freemomo.database.dao.SystemMetaDao
import com.freemomo.database.entity.SyncChangeLogEntity
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "freemomo_user_preferences"
)

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val systemMetaDao: SystemMetaDao,
    private val database: FreeMomoDatabase
) : SettingsRepository {

    companion object {
        private val KEY_SETTINGS_JSON = stringPreferencesKey("user_learning_settings_json")
        private val KEY_DEVICE_ID = stringPreferencesKey("local_device_id")
    }

    override val settingsFlow: Flow<UserLearningSettings> =
        systemMetaDao.observeUserSettings().map { entity ->
            if (entity != null) {
                entity.toDomain()
            } else {
                val prefs = context.userPrefsDataStore.data.first()
                prefs[KEY_SETTINGS_JSON]?.let { raw ->
                    runCatching { EntityMappers.json.decodeFromString<UserLearningSettings>(raw) }.getOrNull()
                } ?: UserLearningSettings()
            }
        }

    override suspend fun getSettings(): UserLearningSettings =
        systemMetaDao.getUserSettings()?.toDomain() ?: database.withTransaction {
            systemMetaDao.getUserSettings()?.toDomain() ?: run {
                val prefs = context.userPrefsDataStore.data.first()
                val decoded = prefs[KEY_SETTINGS_JSON]?.let { raw ->
                    runCatching { EntityMappers.json.decodeFromString<UserLearningSettings>(raw) }.getOrNull()
                } ?: UserLearningSettings()
                systemMetaDao.upsertUserSettings(decoded.toEntity(System.currentTimeMillis()))
                decoded
            }
        }

    override suspend fun updateSettings(transform: (UserLearningSettings) -> UserLearningSettings) {
        val deviceId = getDeviceId()
        database.withTransaction {
            val current = getSettings()
            val now = System.currentTimeMillis()
            val next = transform(current).copy(updatedAtEpochMs = now)
            systemMetaDao.upsertUserSettings(next.toEntity(now))
            systemMetaDao.insertSyncChangeLog(
                SyncChangeLogEntity(
                    eventId = UUID.randomUUID().toString(),
                    logicalClock = systemMetaDao.getMaxLogicalClock() + 1L,
                    entityType = "USER_SETTINGS",
                    entityId = "singleton_1",
                    operation = "UPSERT",
                    payloadJson = EntityMappers.json.encodeToString(next),
                    deviceId = deviceId,
                    synced = false,
                    createdAtEpochMs = now
                )
            )
        }
    }

    override suspend fun getDeviceId(): String {
        val prefs = context.userPrefsDataStore.data.first()
        return prefs[KEY_DEVICE_ID]?.takeIf { it.isNotBlank() }
            ?: context.userPrefsDataStore.edit { current ->
                if (current[KEY_DEVICE_ID].isNullOrBlank()) {
                    current[KEY_DEVICE_ID] = "dev_" + UUID.randomUUID().toString().take(12)
                }
            }[KEY_DEVICE_ID]!!
    }
}
