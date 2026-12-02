package com.freemomo.app.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freemomo.core.io.HashAndEncodingUtils
import com.freemomo.domain.model.AppThemeMode
import com.freemomo.domain.model.RestorePreviewInfo
import com.freemomo.domain.model.StudyMode
import com.freemomo.domain.model.TodayDashboardOverview
import com.freemomo.domain.model.UserLearningSettings
import com.freemomo.domain.model.WebDavConfig
import com.freemomo.domain.repository.BackupManifestRecord
import com.freemomo.domain.repository.BackupRepository
import com.freemomo.domain.repository.SettingsRepository
import com.freemomo.domain.repository.StudyRepository
import com.freemomo.domain.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ProfileAndDataViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val studyRepository: StudyRepository,
    private val backupRepository: BackupRepository,
    private val syncRepository: SyncRepository
) : ViewModel() {

    val settings: StateFlow<UserLearningSettings> =
        settingsRepository.settingsFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserLearningSettings())

    val overview: StateFlow<TodayDashboardOverview?> =
        studyRepository.observeTodayDashboard()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val backups: StateFlow<List<BackupManifestRecord>> =
        backupRepository.observeBackupHistory()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val webDavConfig: StateFlow<WebDavConfig> =
        syncRepository.webDavConfigFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WebDavConfig())

    private val _pendingRestorePreview = MutableStateFlow<Pair<File, RestorePreviewInfo>?>(null)
    val pendingRestorePreview: StateFlow<Pair<File, RestorePreviewInfo>?> = _pendingRestorePreview.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    fun consumeMessage() {
        _toastMessage.value = null
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(themeMode = mode) }
        }
    }

    fun setStudyMode(mode: StudyMode) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(studyMode = mode) }
        }
    }

    fun setAccentUs(preferUs: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(preferUsPronunciation = preferUs) }
        }
    }

    fun setAutoPlayAudio(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(autoPlayAudio = enabled) }
        }
    }

    fun setRolloverHour(hour: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(dayRolloverHour = hour.coerceIn(0, 6)) }
        }
    }

    fun createOneClickBackup(note: String = "手动完整备份", exportUri: Uri? = null) {
        viewModelScope.launch {
            _isBusy.value = true
            runCatching {
                val backupDir = File(appContext.filesDir, "backups").apply { mkdirs() }
                val dest = File(backupDir, "FreeMOMO_Backup_${System.currentTimeMillis()}.zip")
                val manifest = backupRepository.createFullBackupZip(dest, note)
                if (exportUri != null) {
                    appContext.contentResolver.openOutputStream(exportUri)?.use { out ->
                        dest.inputStream().use { it.copyTo(out) }
                    }
                }
                _toastMessage.value = "备份成功：${dest.name}（${manifest.wordCount} 词，${manifest.reviewRecordCount} 条复习记录）"
            }.onFailure { e ->
                _toastMessage.value = "备份失败：${e.message}"
            }
            _isBusy.value = false
        }
    }

    fun previewRestoreFromLocalPath(filePath: String) {
        viewModelScope.launch {
            runCatching {
                val f = File(filePath)
                val info = backupRepository.inspectBackupZip(f)
                _pendingRestorePreview.value = f to info
            }.onFailure { e ->
                _toastMessage.value = "备份包校验失败：${e.message}"
            }
        }
    }

    fun previewRestoreFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val stagedDir = File(appContext.cacheDir, "staged_restore").apply { mkdirs() }
                val stagedFile = File(stagedDir, "staged_${System.currentTimeMillis()}.zip")
                val bytes = appContext.contentResolver.openInputStream(uri)?.use {
                    HashAndEncodingUtils.readAllBytesBounded(it, 256L * 1024 * 1024)
                } ?: throw IllegalArgumentException("无法读取所选备份包")
                stagedFile.writeBytes(bytes)
                val info = backupRepository.inspectBackupZip(stagedFile)
                _pendingRestorePreview.value = stagedFile to info
            }.onFailure { e ->
                _toastMessage.value = "备份包校验未通过：${e.message}"
            }
        }
    }

    fun dismissRestorePreview() {
        _pendingRestorePreview.value = null
    }

    fun confirmRestore() {
        val (file, _) = _pendingRestorePreview.value ?: return
        viewModelScope.launch {
            _isBusy.value = true
            runCatching {
                val manifest = backupRepository.restoreFromBackupZip(file)
                _pendingRestorePreview.value = null
                _toastMessage.value = "恢复成功：已还原 ${manifest.wordCount} 词与 ${manifest.reviewRecordCount} 条学习记录"
            }.onFailure { e ->
                _pendingRestorePreview.value = null
                _toastMessage.value = "恢复异常（已安全回滚原数据）：${e.message}"
            }
            _isBusy.value = false
        }
    }

    fun saveWebDavSettings(config: WebDavConfig, passwordPlaintext: String?) {
        viewModelScope.launch {
            syncRepository.saveWebDavConfig(config, passwordPlaintext)
            _toastMessage.value = "WebDAV 同步配置已加密保存"
        }
    }

    fun testWebDav(config: WebDavConfig, passwordPlaintext: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = syncRepository.testConnection(config, passwordPlaintext)
            _toastMessage.value = res.fold(
                onSuccess = { it },
                onFailure = { "连接测试失败：${it.message}" }
            )
            _isBusy.value = false
        }
    }

    fun triggerManualWebDavSync(config: WebDavConfig, passwordPlaintext: String?) {
        viewModelScope.launch {
            _isBusy.value = true
            syncRepository.saveWebDavConfig(config, passwordPlaintext)
            val result = syncRepository.syncNow()
            _toastMessage.value = result.message
            _isBusy.value = false
        }
    }
}
