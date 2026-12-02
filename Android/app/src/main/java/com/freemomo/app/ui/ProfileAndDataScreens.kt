package com.freemomo.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freemomo.app.viewmodel.ProfileAndDataViewModel
import com.freemomo.domain.model.AppThemeMode
import com.freemomo.domain.model.StudyMode
import com.freemomo.ui.components.MetricPillBadge
import com.freemomo.ui.components.formatDurationMinutes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProfileAndSettingsScreen(
    viewModel: ProfileAndDataViewModel,
    onOpenDataManagement: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenMistakeBook: () -> Unit
) {
    val overview by viewModel.overview.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val webDav by viewModel.webDavConfig.collectAsStateWithLifecycle()
    var showAlgoInfoDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("profile_settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Local Learner Profile Card matching Screenshot S05 (Zero Account / Zero Paywall)
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("FreeMOMO 本地学习者", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                text = "无需注册登录 · 词量上限：无限制 ∞",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Surface(
                            color = Color(0xFFF6C431),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "LOCAL V1.0",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            ProfileStatCol("${overview?.currentStreakDays ?: 0}/${overview?.maxStreakDays ?: 0}", "连续打卡/最大连击")
                            ProfileStatCol("${overview?.totalCheckInDays ?: 0}", "累计学习天数")
                            ProfileStatCol(formatDurationMinutes(overview?.totalCumulativeStudyMs ?: 0L), "累计学习时长")
                        }
                    }
                }
            }
        }

        // Core Study Metrics matching Screenshot S05/S06 green pill rows
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    SettingMetricRow("单词容量上限", "∞ 无限制")
                    HorizontalDivider()
                    SettingMetricRow("已规划记忆的单词量", "${overview?.totalPlannedWords ?: 0}")
                    HorizontalDivider()
                    SettingMetricRow("平均每天新学单词量", "${overview?.avgDailyNewWords ?: 0.0}")
                    HorizontalDivider()
                    SettingMetricRow("平均每天复习单词量", "${overview?.avgDailyReviews ?: 0.0}")
                }
            }
        }

        // Quick Navigation to Data Management (Backup + WebDAV) & Collections
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    NavEntryRow(
                        title = "数据管理（一键 ZIP 备份恢复 · WebDAV 同步）",
                        subtitle = if (webDav.enabled) "WebDAV 已启用 · ${webDav.lastSyncStatus}" else "纯本地存储模式 · 支持跨设备迁移",
                        onClick = onOpenDataManagement,
                        testTag = "row_open_data_management"
                    )
                    HorizontalDivider()
                    NavEntryRow(
                        title = "我的收藏夹",
                        subtitle = "已收藏 ${overview?.favoritesCount ?: 0} 词",
                        onClick = onOpenFavorites
                    )
                    HorizontalDivider()
                    NavEntryRow(
                        title = "顽固生词本",
                        subtitle = "待攻克 ${overview?.mistakeWordsCount ?: 0} 词",
                        onClick = onOpenMistakeBook
                    )
                }
            }
        }

        // Theme, Pronunciation, Rollover, and Algorithm Transparency matching Screenshot S06
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("外观与学习偏好设置", style = MaterialTheme.typography.titleMedium)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("外观主题", style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("默认记忆模式", style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StudyMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.studyMode == mode,
                                    onClick = { viewModel.setStudyMode(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("默认发音口音", style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !settings.preferUsPronunciation,
                                onClick = { viewModel.setAccentUs(false) },
                                label = { Text("英音 UK") }
                            )
                            FilterChip(
                                selected = settings.preferUsPronunciation,
                                onClick = { viewModel.setAccentUs(true) },
                                label = { Text("美音 US") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("展示卡片时自动离线朗读", style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = settings.autoPlayAudio,
                            onCheckedChange = viewModel::setAutoPlayAudio
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("每日刷新时间（凌晨跨日）", style = MaterialTheme.typography.bodyLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0, 2, 4).forEach { hr ->
                                FilterChip(
                                    selected = settings.dayRolloverHour == hr,
                                    onClick = { viewModel.setRolloverHour(hr) },
                                    label = { Text("0$hr:00") }
                                )
                            }
                        }
                    }

                    HorizontalDivider()
                    NavEntryRow(
                        title = "SSP-MMC 记忆算法研究说明",
                        subtitle = "个人自适应记忆因子 θ = %.2f · KDD 2022 MIT 公开模型".format(settings.personalMemoryFactor),
                        onClick = { showAlgoInfoDialog = true }
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "FreeMOMO V1.0.0 (Open-Source Local Edition)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "MIT License · 无账号 · 无追踪 · 支持飞行模式完整运行",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showAlgoInfoDialog) {
        AlertDialog(
            onDismissRequest = { showAlgoInfoDialog = false },
            title = { Text("SSP-MMC + DHP 智能记忆引擎") },
            text = {
                Text(
                    "FreeMOMO 以 MaiMemo 公开的 DHP + SSP-MMC 研究代码为核心算法参考，并用 Kotlin/JVM 独立实现。感谢 MaiMemo, Inc. 公开算法，也感谢论文作者 Ye、Su 和 Cao。\n\n" +
                        "• DHP 使用半衰期和预测回忆率 R(t)=2^(-t/h) 更新单词记忆状态。首次学习时按公开公式初始化半衰期；\n" +
                        "• 默认设置使用 SSP-MMC 策略间隔。“模糊”反馈、当日重现和个人记忆因子 θ（当前 %.2f）是 FreeMOMO 的适配扩展；\n".format(settings.personalMemoryFactor) +
                        "• 本软件为独立开源实现，不包含墨墨商业客户端的私有加密矩阵、商业词库或联网服务。完整来源和许可见 THIRD_PARTY_NOTICES。"
                )
            },
            confirmButton = {
                TextButton(onClick = { showAlgoInfoDialog = false }) { Text("了解") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataManagementScreen(
    viewModel: ProfileAndDataViewModel,
    onBack: () -> Unit
) {
    val backups by viewModel.backups.collectAsStateWithLifecycle()
    val webDav by viewModel.webDavConfig.collectAsStateWithLifecycle()
    val restorePreview by viewModel.pendingRestorePreview.collectAsStateWithLifecycle()
    val toast by viewModel.toastMessage.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var enabled by remember(webDav.enabled) { mutableStateOf(webDav.enabled) }
    var serverUrl by remember(webDav.serverUrl) { mutableStateOf(webDav.serverUrl) }
    var username by remember(webDav.username) { mutableStateOf(webDav.username) }
    var password by remember { mutableStateOf("") }
    var remoteDir by remember(webDav.remoteDirectory) { mutableStateOf(webDav.remoteDirectory) }
    var autoSync by remember(webDav.autoSyncEnabled) { mutableStateOf(webDav.autoSyncEnabled) }
    var syncMinutes by remember(webDav.syncIntervalMinutes) { mutableStateOf(webDav.syncIntervalMinutes.toString()) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toast) {
        toast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    val createBackupSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri != null) viewModel.createOneClickBackup("导出完整备份包", uri)
    }

    val pickRestoreSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) viewModel.previewRestoreFromUri(uri)
    }

    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("数据备份与 WebDAV 同步") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("data_management_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Section 1: Versioned One-Click ZIP Backup & Restore
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("一键完整备份与恢复 (ZIP + SHA-256 校验)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "完整打包词书、单词、记忆状态、复习历史、收藏、生词本、统计与配置。恢复前强制校验 SHA-256 并支持异常自动回滚。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                enabled = !isBusy,
                                onClick = { viewModel.createOneClickBackup() },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_one_click_backup")
                            ) {
                                Icon(Icons.Default.SaveAlt, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("一键本地备份")
                            }
                            OutlinedButton(
                                enabled = !isBusy,
                                onClick = { createBackupSafLauncher.launch("FreeMOMO_Backup_${System.currentTimeMillis()}.zip") },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("另存至外部文件")
                            }
                        }
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = { pickRestoreSafLauncher.launch("application/zip") },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("从外部 ZIP 备份包预览并恢复")
                        }
                    }
                }
            }

            if (backups.isNotEmpty()) {
                item {
                    Text("本地备份历史（点击可预览恢复）", style = MaterialTheme.typography.labelMedium)
                }
                items(backups, key = { it.id }) { rec ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.previewRestoreFromLocalPath(rec.filePath) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(rec.fileName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${dateFmt.format(Date(rec.createdAtEpochMs))} · ${rec.wordCount} 词 · ${rec.reviewRecordCount} 条复习 · ${rec.sizeBytes / 1024} KB",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "SHA-256: ${rec.sha256Checksum.take(20)}...",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Section 2: Optional WebDAV Incremental Sync
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("可选 WebDAV 增量同步", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "兼容 Nextcloud / 群晖 NAS / 坚果云；基于事件日志与时间戳重放合并多设备进度，绝不粗暴覆盖整库",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = enabled, onCheckedChange = { enabled = it })
                        }

                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text("WebDAV 服务器 URL (如 https://nas.example.com/dav)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                label = { Text("用户名") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("密码（留空保持已存密文）") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = remoteDir,
                                onValueChange = { remoteDir = it },
                                label = { Text("远程目录") },
                                modifier = Modifier.weight(1.4f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = syncMinutes,
                                onValueChange = { syncMinutes = it.filter(Char::isDigit) },
                                label = { Text("周期(分钟)") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("后台自动周期同步 (WorkManager)")
                            Switch(checked = autoSync, onCheckedChange = { autoSync = it })
                        }

                        Text(
                            text = "最近状态：${webDav.lastSyncStatus}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        val builtConfig = webDav.copy(
                            enabled = enabled,
                            serverUrl = serverUrl.trim(),
                            username = username.trim(),
                            remoteDirectory = remoteDir.trim().ifBlank { "/FreeMOMO_Sync" },
                            autoSyncEnabled = autoSync,
                            syncIntervalMinutes = syncMinutes.toIntOrNull()?.coerceAtLeast(15) ?: 60
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                enabled = !isBusy && serverUrl.isNotBlank(),
                                onClick = { viewModel.testWebDav(builtConfig, password) },
                                modifier = Modifier.weight(1f)
                            ) { Text("测试连接") }

                            OutlinedButton(
                                enabled = !isBusy,
                                onClick = {
                                    viewModel.saveWebDavSettings(builtConfig, password.takeIf { it.isNotEmpty() })
                                    password = ""
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("保存配置") }

                            Button(
                                enabled = !isBusy && enabled && serverUrl.isNotBlank(),
                                onClick = {
                                    viewModel.triggerManualWebDavSync(builtConfig, password.takeIf { it.isNotEmpty() })
                                    password = ""
                                },
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("立即同步")
                            }
                        }
                    }
                }
            }
        }
    }

    restorePreview?.let { (_, info) ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRestorePreview,
            title = { Text("备份恢复安全预览") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SHA-256 完整性校验：已通过 ✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text("备份时间：${dateFmt.format(Date(info.manifest.createdAtEpochMs))}")
                    Text("包含词书：${info.manifest.wordbookCount} 本  ·  词条：${info.manifest.wordCount} 个")
                    Text("记忆状态：${info.manifest.memoryStateCount} 条  ·  复习记录：${info.manifest.reviewRecordCount} 条")
                    Text("收藏单词：${info.manifest.favoriteCount} 个  ·  生词本：${info.manifest.mistakeCount} 个")
                    info.warnings.forEach { w ->
                        Text("提示：$w", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::confirmRestore) { Text("确认覆盖恢复") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRestorePreview) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ProfileStatCol(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingMetricRow(title: String, badgeText: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        MetricPillBadge(text = badgeText)
    }
}

@Composable
private fun NavEntryRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clickable { onClick() }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}
