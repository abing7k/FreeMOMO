package com.freemomo.app.ui

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freemomo.app.BuildConfig
import com.freemomo.app.viewmodel.ProfileAndDataViewModel
import com.freemomo.domain.model.AppThemeMode
import com.freemomo.domain.model.StudyMode
import com.freemomo.domain.model.studyButtonLabel
import com.freemomo.ui.components.ChoiceRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProfileAndSettingsScreen(
    viewModel: ProfileAndDataViewModel,
    onOpenDataManagement: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenMistakeBook: () -> Unit,
    onOpenMemorySettings: () -> Unit,
    onOpenPronunciationSettings: () -> Unit
) {
    val overview by viewModel.overview.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val webDav by viewModel.webDavConfig.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showReviewButtonOrder by remember { mutableStateOf(false) }

    if (showReviewButtonOrder) {
        ReviewButtonOrderDialog(
            order = settings.orderedReviewButtons,
            onDismiss = { showReviewButtonOrder = false },
            onSave = {
                viewModel.setReviewButtonOrder(it)
                showReviewButtonOrder = false
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .testTag("profile_settings_screen"),
        contentPadding = PaddingValues(bottom = 12.dp)
    ) {
        item {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        Modifier.size(60.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Person, null, Modifier.size(32.dp), MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text("FreeMOMO 本地学习者", fontSize = 19.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(14.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfileStatCol("${overview?.currentStreakDays ?: 0}/${overview?.maxStreakDays ?: 0}", "连续签到/最大连", Modifier.weight(1f))
                        ProfileStatDivider()
                        ProfileStatCol("${overview?.totalCheckInDays ?: 0}", "累计签到", Modifier.weight(1f))
                        ProfileStatDivider()
                        val minutes = ((overview?.totalCumulativeStudyMs ?: 0L) / 60_000).coerceAtLeast(0)
                        ProfileStatCol("%d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60), "累计学习小时", Modifier.weight(1f))
                    }
                }
            }
            ProfileSectionDivider()
            ProfileRow("单词容量上限", "无限制", metric = true)
            ProfileSectionDivider()
            ProfileRow("已规划记忆的单词量", "${overview?.totalPlannedWords ?: 0}", metric = true)
            ProfileRow("平均每天新学单词量", "${overview?.avgDailyNewWords ?: 0.0}", metric = true)
            ProfileRow("平均每天复习单词量", "${overview?.avgDailyReviews ?: 0.0}", metric = true)
        }

        item {
            ProfileSectionDivider()
            ProfilePreference("外观主题") {
                ChoiceRow(AppThemeMode.entries, settings.themeMode, { it.label }, viewModel::setThemeMode)
            }
            ProfilePreference("默认记忆模式") {
                ChoiceRow(StudyMode.entries, settings.studyMode, { it.label }, viewModel::setStudyMode)
            }
            ProfilePreference("每日刷新时间") {
                ChoiceRow(listOf(0, 2, 4), settings.dayRolloverHour, { "0$it:00" }, viewModel::setRolloverHour)
            }
            ProfileRow("发音设置", "离线朗读", onClick = onOpenPronunciationSettings)
            ProfileRow("记忆算法", "SSP-MMC", onClick = onOpenMemorySettings)
            ProfileRow("复习按钮顺序", settings.orderedReviewButtons.joinToString(" · ") { it.studyButtonLabel }) {
                showReviewButtonOrder = true
            }
        }

        item {
            ProfileSectionDivider()
            ProfileRow("数据管理", if (webDav.enabled) "WebDAV" else "本地备份",
                testTag = "row_open_data_management", onClick = onOpenDataManagement)
            ProfileRow("我的收藏夹", "${overview?.favoritesCount ?: 0} 词", onClick = onOpenFavorites)
            ProfileRow("顽固生词本", "${overview?.mistakeWordsCount ?: 0} 词", onClick = onOpenMistakeBook)
            ProfileRow(
                title = "GitHub 项目地址",
                testTag = "row_open_github",
                onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/abing7k/FreeMOMO"))
                    try {
                        context.startActivity(intent)
                    } catch (_: android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(context, "请在浏览器打开 github.com/abing7k/FreeMOMO", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            )
            Text(
                text = "FreeMOMO v${BuildConfig.VERSION_NAME} · MIT License",
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataManagementScreen(
    viewModel: ProfileAndDataViewModel,
    onBack: () -> Unit,
    onDataRestored: () -> Unit
) {
    val context = LocalContext.current
    var showReset by remember { mutableStateOf(false) }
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
            item {
                TextButton(
                    enabled = !isBusy,
                    onClick = { showReset = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("btn_open_reset")
                ) { Text("初始化本机数据") }
            }
        }
    }

    if (showReset) {
        ResetDataDialog(
            onDismiss = { showReset = false },
            onConfirm = {
                showReset = false
                val manager = context.getSystemService(ActivityManager::class.java)
                if (manager?.clearApplicationUserData() != true) viewModel.reportResetFailure()
            }
        )
    }

    restorePreview?.let { (_, info) ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRestorePreview,
            title = { Text("备份恢复安全预览") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SHA-256 完整性校验：已通过 ✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text("恢复会替换本机数据，继续前将自动保存一份当前数据的恢复前备份。")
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
                Button(onClick = { viewModel.confirmRestore(onDataRestored) }, enabled = !isBusy) { Text("确认覆盖恢复") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRestorePreview) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ProfileSectionDivider() {
    Spacer(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)))
}

@Composable
private fun ProfileRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    )
}

@Composable
private fun ProfilePreference(title: String, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, Modifier.weight(2f), fontSize = 14.sp)
        Box(Modifier.weight(3.5f)) { content() }
    }
    ProfileRowDivider()
}

@Composable
private fun ProfileStatCol(value: String, label: String, modifier: Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 17.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ProfileStatDivider() {
    VerticalDivider(Modifier.height(22.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}

@Composable
private fun ProfileRow(
    title: String,
    value: String? = null,
    metric: Boolean = false,
    testTag: String? = null,
    onClick: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, Modifier.weight(1f), fontSize = 14.sp)
        if (value != null) {
            if (metric) {
                Box(
                    Modifier.width(82.dp).heightIn(min = 30.dp).background(colors.primary, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(value, color = colors.onPrimary, fontSize = 14.sp)
                }
            } else {
                Text(value, color = colors.onSurfaceVariant, fontSize = 13.sp)
            }
        }
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), colors.onSurfaceVariant)
        }
    }
    ProfileRowDivider()
}
