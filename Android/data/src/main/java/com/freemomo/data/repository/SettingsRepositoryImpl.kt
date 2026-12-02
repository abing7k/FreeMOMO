package com.freemomo.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.data.mapper.EntityMappers.toDomain
import com.freemomo.data.mapper.EntityMappers.toEntity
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
    private val systemMetaDao: SystemMetaDao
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

    override suspend fun getSettings(): UserLearningSettings {
        val dbRow = systemMetaDao.getUserSettings()
        if (dbRow != null) return dbRow.toDomain()

        val prefs = context.userPrefsDataStore.data.first()
        val decoded = prefs[KEY_SETTINGS_JSON]?.let { raw ->
            runCatching { EntityMappers.json.decodeFromString<UserLearningSettings>(raw) }.getOrNull()
        } ?: UserLearningSettings()
        val now = System.currentTimeMillis()
        systemMetaDao.upsertUserSettings(decoded.toEntity(now))
        return decoded
    }

    override suspend fun updateSettings(transform: (UserLearningSettings) -> UserLearningSettings) {
        val current = getSettings()
        val now = System.currentTimeMillis()
        val next = transform(current).copy(updatedAtEpochMs = now)

        systemMetaDao.upsertUserSettings(next.toEntity(now))
        context.userPrefsDataStore.edit { prefs ->
            prefs[KEY_SETTINGS_JSON] = EntityMappers.json.encodeToString(next)
        }

        val clock = systemMetaDao.getMaxLogicalClock() + 1L
        systemMetaDao.insertSyncChangeLog(
            SyncChangeLogEntity(
                eventId = UUID.randomUUID().toString(),
                logicalClock = clock,
                entityType = "USER_SETTINGS",
                entityId = "singleton_1",
                operation = "UPSERT",
                payloadJson = EntityMappers.json.encodeToString(next),
                deviceId = getDeviceId(),
                synced = false,
                createdAtEpochMs = now
            )
        )
    }

    override suspend fun getDeviceId(): String {
        val prefs = context.userPrefsDataStore.data.first()
        val existing = prefs[KEY_DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = "dev_" + UUID.randomUUID().toString().take(12)
        context.userPrefsDataStore.edit { it[KEY_DEVICE_ID] = generated }
        return generated
    }
}
