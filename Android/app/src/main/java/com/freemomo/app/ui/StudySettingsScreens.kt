package com.freemomo.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freemomo.algorithm.model.ReviewPriority
import com.freemomo.app.viewmodel.ProfileAndDataViewModel
import com.freemomo.core.audio.OfflineSpeechEngine
import com.freemomo.ui.components.ChoiceRow

private fun orderLabel(priority: ReviewPriority): String = when (priority) {
    ReviewPriority.LOWEST_RECALL_FIRST -> "预计回忆率最低优先"
    ReviewPriority.OVERDUE_FIRST -> "到期时间较早优先"
    ReviewPriority.DIFFICULTY_FIRST -> "难词优先"
}

@Composable
internal fun MemorySettingsScreen(viewModel: ProfileAndDataViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val reviewCount by viewModel.reviewCount.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var orderDialog by remember { mutableStateOf(false) }
    var researchDialog by remember { mutableStateOf(false) }
    SettingsPage("记忆算法", viewModel, onBack) {
        SettingSection("当日复习算法")
        SettingOptions(
            "每日复习量和新学量",
            "合并时已复习和待复习词占用每日目标。分开时独立计算新词目标。",
            listOf(true, false), settings.combinedDailyGoal, { if (it) "合并" else "分开" },
            viewModel::setCombinedDailyGoal
        )
        SettingLink("当日单词学习顺序", orderLabel(settings.reviewPriority)) { orderDialog = true }
        SettingOptions(
            "预计复习间隔", "在反馈按钮下方显示预计间隔。",
            listOf(false, true), settings.showReviewIntervals, { if (it) "显示" else "隐藏" },
            viewModel::setShowIntervals
        )
        SettingOptions(
            "允许模糊完成复习", "启用后，重复出现的卡片再次评为模糊即可完成当日复习。",
            listOf(false, true), settings.allowVagueCompletion, { if (it) "允许" else "不允许" },
            viewModel::setVagueCompletion
        )
        SettingSection("长期复习算法")
        SettingValue("当前记忆力", "自适应记忆因子 θ = %.2f".format(settings.personalMemoryFactor))
        SettingLink("记忆研究", "MaiMemo · 公开研究与源代码") { researchDialog = true }
        SettingSection("记忆算法")
        SettingValue("当前应用算法版本", "SSP-MMC + DHP（KDD 2022）")
        SettingValue("用户记忆行为条数", "$reviewCount 条跨日调度记录")
    }
    if (orderDialog) AlertDialog(
        onDismissRequest = { orderDialog = false },
        title = { Text("当日单词学习顺序") },
        text = {
            Column {
                ReviewPriority.entries.forEach { priority ->
                    TextButton(onClick = {
                        viewModel.setReviewPriority(priority)
                        orderDialog = false
                    }) { Text(orderLabel(priority)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { orderDialog = false }) { Text("关闭") } }
    )
    if (researchDialog) AlertDialog(
        onDismissRequest = { researchDialog = false },
        title = { Text("SSP-MMC 记忆研究") },
        text = { Text("FreeMOMO 的 Kotlin 引擎基于 MaiMemo 公开的 SSP-MMC 与 DHP 研究。θ 为 FreeMOMO 的个性化参数。感谢 MaiMemo 与论文作者公开研究代码。") },
        confirmButton = {
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/maimemo/SSP-MMC")))
                } catch (_: ActivityNotFoundException) {
                    // The address remains visible in the project documentation.
                }
            }) { Text("查看 GitHub") }
        },
        dismissButton = { TextButton(onClick = { researchDialog = false }) { Text("关闭") } }
    )
}

@Composable
internal fun PronunciationSettingsScreen(viewModel: ProfileAndDataViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val error by viewModel.audioError.collectAsStateWithLifecycle()
    val playing by viewModel.audioPlaying.collectAsStateWithLifecycle()
    val generating by viewModel.audioGenerating.collectAsStateWithLifecycle()
    val repeats = listOf(0, 1, 2, 3)
    val repeatLabel: (Int) -> String = { if (it == 0) "关" else "${it}次" }
    SettingsPage("发音设置", viewModel, onBack) {
        SettingSection("发音引擎")
        SettingOptions(
            "选择引擎", "Google 在线会将要朗读的文字发送给 Google。",
            listOf(false, true), settings.googleOnlinePronunciation,
            { if (it) "Google 在线" else "本地离线" }, viewModel::setGoogleOnlinePronunciation
        )
        SettingOptions("口音", null, listOf(true, false), settings.preferUsPronunciation,
            { if (it) "美音" else "英音" }, viewModel::setAccentUs)
        if (settings.googleOnlinePronunciation) {
            SettingValue("音色", "由 Google 根据口音提供")
        } else {
            SettingOptions("音色", "男声使用模型自带的中文男声音色试读英语。", listOf(false, true), settings.malePronunciation,
                { if (it) "男声" else "女声" }, viewModel::setMalePronunciation)
        }
        val rates = listOf(0.8f, 1f, 1.2f)
        SettingOptions("语速", null, rates, rates.minBy { kotlin.math.abs(it - settings.speechRate) },
            { if (it < 1f) "慢" else if (it > 1f) "快" else "中" }, viewModel::setSpeechRate)
        val previewStatus = when {
            playing -> "正在播放"
            generating -> "正在生成语音"
            else -> if (settings.googleOnlinePronunciation) "Google 在线" else OfflineSpeechEngine.DISPLAY_NAME
        }
        SettingLink("试听发音", previewStatus) { viewModel.previewPronunciation() }
        error?.let { SettingValue("试听提示", it) }

        SettingSection("自动播放")
        SettingSwitch("单词自动播放", settings.wordAutoPlayEnabled, viewModel::setWordAutoPlay)
        if (settings.wordAutoPlayEnabled) {
            SettingOptions("看到卡片时读单词", "打开一张卡片，释义还没显示时播放。",
                repeats, settings.automaticWordBeforeRepeats, repeatLabel, viewModel::setBeforeAnswerAudio)
            SettingOptions("翻开答案时读单词", "点一下卡片显示释义时播放。",
                repeats, settings.automaticWordAfterRepeats, repeatLabel, viewModel::setAfterAnswerAudio)
        }
        SettingSwitch(
            "例句自动播放", settings.autoPlayExampleAudio, viewModel::setExampleAutoPlay,
            description = "翻开答案后朗读第一条例句"
        )
        SettingSwitch("显示例句播放按钮", settings.sentenceAudio, viewModel::setSentenceAudio)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { viewModel.clearAudioError() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(
    title: String,
    viewModel: ProfileAndDataViewModel,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    val message by viewModel.toastMessage.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            CenterAlignedTopAppBar(title = { Text(title) }, navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
            })
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp)
        ) {
            item { Column { content() } }
        }
    }
}

@Composable
private fun SettingSection(label: String) {
    Text(
        label, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(14.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SettingValue(title: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SettingLink(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun <T> SettingOptions(
    title: String,
    description: String?,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(if (options.size == 2) 0.85f else 1.3f).widthIn(max = 310.dp)) {
            ChoiceRow(options, selected, label, onSelect)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}


@Composable
private fun SettingSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null
) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
