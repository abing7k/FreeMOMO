package com.freemomo.learning.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.domain.model.StudyMode
import com.freemomo.domain.model.StudySessionCard
import com.freemomo.domain.model.TodayDashboardOverview
import com.freemomo.learning.ActiveStudySessionUiState
import com.freemomo.learning.LearningViewModel
import com.freemomo.ui.components.buildHighlightedSentence
import com.freemomo.ui.components.formatDurationMinutes
import com.freemomo.ui.theme.LocalFreeMomoColors

@Composable
fun StudyTabRootScreen(
    viewModel: LearningViewModel,
    onOpenWordDetail: (String) -> Unit,
    onNavigateToWordbooks: () -> Unit,
    onNavigateToReviewQueue: () -> Unit
) {
    val dashboard by viewModel.dashboardState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val audioError by viewModel.audioError.collectAsStateWithLifecycle()

    audioError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::clearAudioError,
            title = { Text("无法发音") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::clearAudioError) { Text("知道了") } }
        )
    }

    session.error?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::clearError,
            title = { Text("学习进度") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::clearError) { Text("知道了") } }
        )
    }

    if (session.isInSession && session.currentCard != null) {
        StudySessionCardScreen(
            sessionState = session,
            studyMode = settings.studyMode,
            preferUsPronunciation = settings.preferUsPronunciation,
            showReviewIntervals = settings.showReviewIntervals,
            sentenceAudio = settings.sentenceAudio,
            onBack = viewModel::exitSession,
            onReveal = viewModel::revealCard,
            onToggleExampleZh = viewModel::toggleExampleChinese,
            onSpeakUk = { text -> viewModel.speakWord(text, useUsAccent = false) },
            onSpeakUs = { text -> viewModel.speakWord(text, useUsAccent = true) },
            onToggleFavorite = viewModel::toggleCurrentWordFavorite,
            onMarkMastered = viewModel::markCurrentWordMastered,
            onOpenDetail = onOpenWordDetail,
            onSubmitRating = viewModel::submitRating
        )
    } else {
        HomeDashboardScreen(
            overview = dashboard,
            dailyGoal = settings.dailyNewWordsGoal,
            studyMode = settings.studyMode,
            combinedDailyGoal = settings.combinedDailyGoal,
            estimatedDailyNewWords = settings.estimatedNewWordsPerDay(
                dashboard?.avgDailyNewWords ?: 0.0, dashboard?.dueReviewsCount ?: 0
            ),
            sessionCompleted = session.sessionCompletedBanner,
            onStartMixedSession = {
                if (dashboard?.let { it.dueReviewsCount == 0 && it.remainingNewWordsToday == 0 &&
                        (it.activeWordbook?.unselectedWords ?: 0) > 0 } == true) {
                    onNavigateToWordbooks()
                } else {
                    viewModel.startSession(includeNewWords = true, includeDueReviews = true)
                }
            },
            onStartReviewOnly = onNavigateToReviewQueue,
            onStartNewOnly = {
                if (dashboard?.remainingNewWordsToday == 0) onNavigateToWordbooks()
                else viewModel.startSession(includeNewWords = true, includeDueReviews = false)
            },
            onStartMistakeDrill = { viewModel.startSession(mistakeBookOnly = true) },
            onOpenWordbooks = onNavigateToWordbooks
        )
    }
}

@Composable
fun HomeDashboardScreen(
    overview: TodayDashboardOverview?,
    dailyGoal: Int,
    studyMode: StudyMode,
    sessionCompleted: Boolean,
    onStartMixedSession: () -> Unit,
    onStartReviewOnly: () -> Unit,
    onStartNewOnly: () -> Unit,
    onStartMistakeDrill: () -> Unit,
    onOpenWordbooks: () -> Unit,
    combinedDailyGoal: Boolean = false,
    estimatedDailyNewWords: Int = dailyGoal
) {
    val extColors = LocalFreeMomoColors.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("home_dashboard_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                extColors.headerGradientStart,
                                extColors.headerGradientMid,
                                extColors.headerGradientEnd
                            )
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "FreeMOMO 智能记忆",
                            color = Color.White,
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "本地离线 · SSP-MMC",
                                modifier = Modifier.weight(1f),
                                color = Color.White.copy(alpha = 0.88f),
                                style = MaterialTheme.typography.labelMedium
                            )
                            Surface(
                                color = Color.White.copy(alpha = 0.20f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "连续 ${overview?.currentStreakDays ?: 0} 天",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HeroMetricItem("待复习", "${overview?.dueReviewsCount ?: 0}", Modifier.weight(1f))
                        HeroMetricItem("待新学", "${overview?.remainingNewWordsToday ?: dailyGoal}", Modifier.weight(1f))
                        HeroMetricItem("今日已学", "${(overview?.studiedNewToday ?: 0) + (overview?.reviewedToday ?: 0)}", Modifier.weight(1f))
                        HeroMetricItem("今日时长", formatDurationMinutes(overview?.studyDurationTodayMs ?: 0L), Modifier.weight(1f))
                    }
                }
            }
        }

        if (sessionCompleted) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "当前学习队列已完成。可在选词页继续选入新词。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val book = overview?.activeWordbook
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = book?.name ?: "大学英语四级核心词书 (CET-4)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${studyMode.label}模式 · ${if (combinedDailyGoal) "每日总量" else "每日新词"} $dailyGoal 词",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = onOpenWordbooks) {
                            Text("切换词书")
                        }
                    }

                    val progress = if ((book?.totalWords ?: 0) > 0) {
                        (book!!.learnedWords.toFloat() / book.totalWords.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )

                    val estimate = if (book != null && book.unlearnedWords > 0 && estimatedDailyNewWords > 0) {
                        " · 预计 ${book.estimatedDaysToFinish(estimatedDailyNewWords)} 天完成"
                    } else ""
                    Text(
                        text = "已规划 ${book?.selectedWords ?: 0} / ${book?.totalWords ?: 0} 词 · 已熟知 ${book?.masteredWords ?: 0} 词$estimate",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onStartMixedSession,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("btn_start_study"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "开始学习 / 复习",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onStartReviewOnly,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("复习队列 (${overview?.dueReviewsCount ?: 0})", textAlign = TextAlign.Center)
                        }
                        OutlinedButton(
                            onClick = onStartNewOnly,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("仅学新词", textAlign = TextAlign.Center)
                        }
                    }

                    if ((overview?.mistakeWordsCount ?: 0) > 0) {
                        OutlinedButton(
                            onClick = onStartMistakeDrill,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = extColors.feedbackForgot)
                        ) {
                            Text("生词本顽固词特训 (${overview?.mistakeWordsCount ?: 0} 词)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetricItem(label: String, value: String, modifier: Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun StudySessionCardScreen(
    sessionState: ActiveStudySessionUiState,
    studyMode: StudyMode,
    preferUsPronunciation: Boolean = true,
    showReviewIntervals: Boolean = true,
    sentenceAudio: Boolean = true,
    onBack: () -> Unit,
    onReveal: () -> Unit,
    onToggleExampleZh: () -> Unit,
    onSpeakUk: (String) -> Unit,
    onSpeakUs: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onMarkMastered: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onSubmitRating: (ReviewRating) -> Unit
) {
    val card = sessionState.currentCard ?: return
    val word = card.snapshot.word
    val extColors = LocalFreeMomoColors.current
    val haptic = LocalHapticFeedback.current
    val revealed = sessionState.isDefinitionRevealed
    val progressLabel = "${sessionState.completedCount + 1}/${(sessionState.completedCount + sessionState.queue.size).coerceAtLeast(1)}"
    var showWordActions by remember(card.snapshot.word.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("study_card_screen")
    ) {
        AnimatedContent(
            targetState = revealed,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.weight(1f),
            label = "study_card_transition"
        ) { showAnswer ->
            if (!showAnswer) {
                Column(modifier = Modifier.fillMaxSize()) {
                    StudyCardHeader(
                        card = card,
                        word = word,
                        progressLabel = progressLabel,
                        studyMode = studyMode,
                        preferUsPronunciation = preferUsPronunciation,
                        revealed = false,
                        showWordActions = showWordActions,
                        onShowWordActionsChange = { showWordActions = it },
                        onBack = onBack,
                        onToggleFavorite = onToggleFavorite,
                        onMarkMastered = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onMarkMastered()
                        },
                        onOpenDetail = { onOpenDetail(word.id) },
                        onSpeakUk = { onSpeakUk(word.word) },
                        onSpeakUs = { onSpeakUs(word.word) }
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clickable(onClick = onReveal)
                            .testTag("tap_to_reveal_area"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "请回忆单词发音和释义",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "点击屏幕显示答案",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        StudyCardHeader(
                            card = card,
                            word = word,
                            progressLabel = progressLabel,
                            studyMode = studyMode,
                            preferUsPronunciation = preferUsPronunciation,
                            revealed = true,
                            showWordActions = showWordActions,
                            onShowWordActionsChange = { showWordActions = it },
                            onBack = onBack,
                            onToggleFavorite = onToggleFavorite,
                            onMarkMastered = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onMarkMastered()
                            },
                            onOpenDetail = { onOpenDetail(word.id) },
                            onSpeakUk = { onSpeakUk(word.word) },
                            onSpeakUs = { onSpeakUs(word.word) }
                        )
                    }

                    if (word.examples.isNotEmpty()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "例句",
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = if (sessionState.showExampleChinese) "A中" else "A",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable(onClick = onToggleExampleZh)
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                HorizontalDivider(color = extColors.headerDivider)
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp)
                                ) {
                                    word.examples.forEach { example ->
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = buildHighlightedSentence(
                                                        sentence = example.english,
                                                        targetWord = example.highlightWord.ifBlank { word.word }
                                                    ),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (sentenceAudio) IconButton(
                                                    onClick = {
                                                        if (preferUsPronunciation) onSpeakUs(example.english) else onSpeakUk(example.english)
                                                    },
                                                    modifier = Modifier.size(34.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                                        contentDescription = "朗读例句",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                            if (sessionState.showExampleChinese && example.chinese.isNotBlank()) {
                                                Text(
                                                    text = example.chinese,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (word.rootsAndAffixes.isNotBlank() || word.phrases.isNotEmpty()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                HorizontalDivider(color = extColors.headerDivider)
                                Text(
                                    text = "助记",
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (word.rootsAndAffixes.isNotBlank()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Surface(
                                                color = extColors.feedbackMastered.copy(alpha = 0.78f),
                                                shape = RoundedCornerShape(5.dp)
                                            ) {
                                                Text(
                                                    text = "词源",
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                )
                                            }
                                            Text(
                                                text = word.rootsAndAffixes,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                    word.phrases.forEach { phrase ->
                                        Text(
                                            text = "${phrase.phrase}  ${phrase.meaning}",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (word.inflections.isNotBlank()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                HorizontalDivider(color = extColors.headerDivider)
                                Text(
                                    text = "词形变化",
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = "时态",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        text = word.inflections,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }
                        }
                    }

                    if (word.customNote.isNotBlank()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                HorizontalDivider(color = extColors.headerDivider)
                                Text(
                                    text = "我的笔记：${word.customNote}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }

        if (revealed) {
            val knownLabel = card.ratingPreviews[ReviewRating.KNOWN]?.displayLabel ?: ""
            val vagueLabel = card.ratingPreviews[ReviewRating.VAGUE]?.displayLabel ?: ""
            val forgotLabel = card.ratingPreviews[ReviewRating.FORGOT]?.displayLabel ?: ""

            Surface(
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    RatingActionButton(
                        title = "认识",
                        subtitle = if (showReviewIntervals) knownLabel else "",
                        backgroundColor = extColors.feedbackKnown,
                        darkTheme = extColors.isDark,
                        modifier = Modifier.weight(1f).testTag("btn_rating_known"),
                        enabled = !sessionState.isSaving,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSubmitRating(ReviewRating.KNOWN)
                        }
                    )
                    RatingActionButton(
                        title = "模糊",
                        subtitle = if (showReviewIntervals) vagueLabel else "",
                        backgroundColor = extColors.feedbackVague,
                        darkTheme = extColors.isDark,
                        modifier = Modifier.weight(1f).testTag("btn_rating_vague"),
                        enabled = !sessionState.isSaving,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSubmitRating(ReviewRating.VAGUE)
                        }
                    )
                    RatingActionButton(
                        title = "忘记",
                        subtitle = if (showReviewIntervals) forgotLabel else "",
                        backgroundColor = extColors.feedbackForgot,
                        darkTheme = extColors.isDark,
                        modifier = Modifier.weight(1f).testTag("btn_rating_forgot"),
                        enabled = !sessionState.isSaving,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSubmitRating(ReviewRating.FORGOT)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun StudyCardHeader(
    card: StudySessionCard,
    word: com.freemomo.domain.model.VocabularyWord,
    progressLabel: String,
    studyMode: StudyMode,
    preferUsPronunciation: Boolean,
    revealed: Boolean,
    showWordActions: Boolean,
    onShowWordActionsChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onMarkMastered: () -> Unit,
    onOpenDetail: () -> Unit,
    onSpeakUk: () -> Unit,
    onSpeakUs: () -> Unit
) {
    val extColors = LocalFreeMomoColors.current
    val showSpelling = revealed || studyMode == StudyMode.EN_TO_ZH
    val showDefinition = revealed || studyMode == StudyMode.ZH_TO_EN

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        extColors.headerGradientStart,
                        extColors.headerGradientMid,
                        extColors.headerGradientEnd
                    )
                )
            )
            .padding(horizontal = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = extColors.headerForeground
                )
            }
            Text(
                text = progressLabel,
                fontSize = 15.sp,
                color = extColors.headerForeground.copy(alpha = 0.76f)
            )
            if (card.intraSessionAttempts > 0) {
                Text(
                    text = " · ${card.intraSessionAttempts}",
                    fontSize = 13.sp,
                    color = extColors.headerForeground.copy(alpha = 0.70f),
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onMarkMastered),
                contentAlignment = Alignment.Center
            ) {
                Text("熟", color = extColors.headerForeground, fontSize = 15.sp)
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clickable { onShowWordActionsChange(true) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "更多单词操作",
                        tint = extColors.headerForeground
                    )
                }
                DropdownMenu(
                    expanded = showWordActions,
                    onDismissRequest = { onShowWordActionsChange(false) }
                ) {
                    DropdownMenuItem(
                        text = { Text(if (card.snapshot.isFavorite) "取消收藏" else "加入收藏夹") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (card.snapshot.isFavorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            onShowWordActionsChange(false)
                            onToggleFavorite()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("单词详情") },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                        onClick = {
                            onShowWordActionsChange(false)
                            onOpenDetail()
                        }
                    )
                }
            }
        }

        Text(
            text = if (showSpelling) word.word else "请根据释义或发音回忆英文单词",
            fontSize = 36.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            color = extColors.headerWord,
            maxLines = 1,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 1.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 1.dp, bottom = 3.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (preferUsPronunciation) {
                PhoneticAudioChip(
                    tag = "美",
                    phonetic = if (showSpelling && word.phoneticUs.isNotBlank()) "[${word.phoneticUs}]" else "发音",
                    foreground = extColors.headerForeground,
                    onClick = onSpeakUs
                )
            } else {
                PhoneticAudioChip(
                    tag = "英",
                    phonetic = if (showSpelling && word.phoneticUk.isNotBlank()) "[${word.phoneticUk}]" else "发音",
                    foreground = extColors.headerForeground,
                    onClick = onSpeakUk
                )
            }
        }

        if (showDefinition) {
            HorizontalDivider(
                modifier = Modifier.padding(top = 3.dp),
                color = extColors.headerDivider,
                thickness = 0.7.dp
            )
            Column(
                modifier = Modifier.padding(top = 9.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                word.chineseDefinition.lines().filter(String::isNotBlank).forEach { definition ->
                    Text(
                        text = definition,
                        fontSize = 17.sp,
                        lineHeight = 24.sp,
                        color = extColors.headerForeground
                    )
                }
                if (revealed && word.englishDefinition.isNotBlank()) {
                    Text(
                        text = word.englishDefinition,
                        style = MaterialTheme.typography.bodyMedium,
                        color = extColors.headerForeground.copy(alpha = 0.82f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PhoneticAudioChip(
    tag: String,
    phonetic: String,
    foreground: Color,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Surface(
            color = foreground.copy(alpha = 0.12f),
            shape = RoundedCornerShape(4.dp)
        ) {
            Text(
                text = tag,
                fontSize = 11.sp,
                color = foreground,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = phonetic,
            fontSize = 15.sp,
            color = foreground
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = "发音",
            tint = foreground,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun RatingActionButton(
    title: String,
    subtitle: String,
    backgroundColor: Color,
    darkTheme: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 3.dp),
        border = if (darkTheme) androidx.compose.foundation.BorderStroke(1.dp, backgroundColor) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (darkTheme) Color.Transparent else backgroundColor,
            contentColor = if (darkTheme) backgroundColor else Color.White
        )
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (darkTheme) backgroundColor else Color.White
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = if (darkTheme) backgroundColor.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
            )
        }
    }
}
