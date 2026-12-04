package com.freemomo.app.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freemomo.algorithm.model.ReviewPriority
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.core.audio.PronunciationAccent
import com.freemomo.core.audio.PronunciationVoice
import com.freemomo.core.audio.PronunciationPlayer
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    private val syncRepository: SyncRepository,
    private val pronunciationPlayer: PronunciationPlayer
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

    fun reportResetFailure() {
        _toastMessage.value = "系统未能初始化本机数据"
    }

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

    fun setAccentUs(preferUs: Boolean) = changeSettings { it.copy(preferUsPronunciation = preferUs) }
    fun setMalePronunciation(male: Boolean) = changeSettings { it.copy(malePronunciation = male) }

    val reviewCount = studyRepository.observeReviewCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val audioError = pronunciationPlayer.error
    val audioPlaying = pronunciationPlayer.playing
    val audioGenerating = pronunciationPlayer.generating

    fun setCombinedDailyGoal(combined: Boolean) = changeSettings { it.copy(combinedDailyGoal = combined) }
    fun setReviewPriority(priority: ReviewPriority) = changeSettings { it.copy(reviewPriority = priority) }
    fun setReviewButtonOrder(order: List<ReviewRating>) = changeSettings { it.copy(reviewButtonOrder = order) }
    fun setShowIntervals(show: Boolean) = changeSettings { it.copy(showReviewIntervals = show) }
    fun setVagueCompletion(allow: Boolean) = changeSettings { it.copy(allowVagueCompletion = allow) }
    fun setGoogleOnlinePronunciation(online: Boolean) {
        pronunciationPlayer.stop()
        changeSettings { it.copy(googleOnlinePronunciation = online) }
    }

    fun setSpeechRate(rate: Float) = changeSettings { it.copy(speechRate = rate) }
    fun setWordAutoPlay(enabled: Boolean) = changeSettings { it.copy(wordAutoPlayOverride = enabled) }
    fun setExampleAutoPlay(enabled: Boolean) = changeSettings { it.copy(autoPlayExampleAudio = enabled) }
    fun setBeforeAnswerAudio(count: Int) = changeSettings {
        it.copy(audioBeforeCount = count, wordAutoPlayOverride = count > 0 || it.audioAfterCount > 0)
    }
    fun setAfterAnswerAudio(count: Int) = changeSettings {
        it.copy(
            audioBeforeCount = it.automaticWordBeforeRepeats,
            audioAfterCount = count,
            wordAutoPlayOverride = count > 0 || it.automaticWordBeforeRepeats > 0
        )
    }
    fun setSentenceAudio(enabled: Boolean) = changeSettings { it.copy(sentenceAudio = enabled) }

    private fun changeSettings(transform: (UserLearningSettings) -> UserLearningSettings) {
        viewModelScope.launch {
            try {
                settingsRepository.updateSettings(transform)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _toastMessage.value = "无法保存设置，请重试。"
            }
        }
    }

    fun previewPronunciation() {
        val current = settings.value
        pronunciationPlayer.speak(
            text = "The train will arrive at the central station in ten minutes.",
            voice = PronunciationVoice(
                if (current.preferUsPronunciation) PronunciationAccent.US else PronunciationAccent.UK,
                current.malePronunciation,
                current.googleOnlinePronunciation
            ),
            rate = current.speechRate
        )
    }

    fun clearAudioError() = pronunciationPlayer.clearError()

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
                if (exportUri != null) withContext(Dispatchers.IO) {
                    val output = appContext.contentResolver.openOutputStream(exportUri)
                        ?: error("无法写入导出位置，已保留应用内备份")
                    output.use { out -> dest.inputStream().use { it.copyTo(out) } }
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
                try {
                    withContext(Dispatchers.IO) {
                        val input = appContext.contentResolver.openInputStream(uri)
                            ?: throw IllegalArgumentException("无法读取所选备份包")
                        input.use { source ->
                            stagedFile.outputStream().use { output ->
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                var total = 0L
                                while (true) {
                                    val count = source.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= 256L * 1024 * 1024) { "备份文件过大" }
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                    }
                    val info = backupRepository.inspectBackupZip(stagedFile)
                    dismissRestorePreview()
                    _pendingRestorePreview.value = stagedFile to info
                } catch (error: Throwable) {
                    stagedFile.delete()
                    throw error
                }
            }.onFailure { e ->
                _toastMessage.value = "备份包校验未通过：${e.message}"
            }
        }
    }

    fun dismissRestorePreview() {
        val file = _pendingRestorePreview.value?.first
        _pendingRestorePreview.value = null
        if (file?.parentFile == File(appContext.cacheDir, "staged_restore")) file.delete()
    }

    fun confirmRestore(onRestored: () -> Unit) {
        val (file, _) = _pendingRestorePreview.value ?: return
        if (_isBusy.value) return
        _isBusy.value = true
        viewModelScope.launch {
            runCatching {
                val manifest = backupRepository.restoreFromBackupZip(file)
                onRestored()
                dismissRestorePreview()
                _toastMessage.value = "恢复成功，已保留恢复前备份。已还原 ${manifest.wordCount} 词与 ${manifest.reviewRecordCount} 条学习记录"
            }.onFailure { e ->
                dismissRestorePreview()
                _toastMessage.value = "恢复未完成：${e.message}"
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
