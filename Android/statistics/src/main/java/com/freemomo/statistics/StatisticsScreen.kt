package com.freemomo.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.freemomo.domain.model.DailyStatPoint
import com.freemomo.domain.model.StatisticsBundle
import com.freemomo.domain.repository.StatisticsRepository
import com.freemomo.ui.components.ChoiceRow
import com.freemomo.ui.components.formatDurationMinutes
import com.freemomo.ui.theme.LocalFreeMomoColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

@HiltViewModel
class StatisticsViewModel @Inject constructor(
    statisticsRepository: StatisticsRepository
) : ViewModel() {
    val statsState: StateFlow<StatisticsBundle?> =
        statisticsRepository.observeStatistics()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun StatisticsScreen(viewModel: StatisticsViewModel) {
    val stats by viewModel.statsState.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("遗忘曲线", "学习情况", "记忆持久度")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .testTag("statistics_screen")
    ) {
        TabRow(
            selectedTabIndex = selectedTab,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                    }
                }
            }
        }

        val bundle = stats
        if (bundle == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在计算本地统计图表...")
            }
        } else {
            when (selectedTab) {
                0 -> ForgettingCurveSubTab(bundle)
                1 -> DailyOverviewSubTab(bundle)
                else -> MemoryPersistenceSubTab(bundle)
            }
        }
    }
}

@Composable
private fun ForgettingCurveSubTab(bundle: StatisticsBundle) {
    val extColors = LocalFreeMomoColors.current
    val userColor = extColors.feedbackForgot
    val ebbColor = MaterialTheme.colorScheme.primary

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    val days = (0..10).toList()
                    StudyChart(
                        dayLabels = days.map { day -> futureDayLabel(day) },
                        todayIndex = 0,
                        axisWidth = 36.dp,
                        plotHeight = 300.dp,
                        yLabels = (100 downTo 0 step 10).map { "$it%" }
                    ) { slotWidth, top, height ->
                        fun plotCurve(points: List<Double>, color: Color) {
                            val path = Path()
                            val offsets = points.take(days.size).mapIndexed { index, value ->
                                Offset(
                                    x = (index + 0.5f) * slotWidth,
                                    y = top + height * (1f - value.toFloat().coerceIn(0f, 1f))
                                )
                            }
                            offsets.forEachIndexed { index, point ->
                                if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                            }
                            drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                            offsets.forEach { point -> drawCircle(color, radius = 2.5.dp.toPx(), center = point) }
                        }

                        plotCurve(bundle.ebbinghausCurve, ebbColor)
                        plotCurve(bundle.userForgettingCurve, userColor)
                    }

                    Spacer(Modifier.height(14.dp))
                    LegendRow(color = userColor, text = "你的学习遗忘曲线（10天后平均保留率 ${(bundle.userForgettingCurve.lastOrNull()?.times(100))?.roundToInt() ?: 0}%）")
                    Spacer(Modifier.height(6.dp))
                    LegendRow(color = ebbColor, text = "艾宾浩斯遗忘曲线 The Ebbinghaus Forgetting Curve")
                }
            }
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "坚持使用 FreeMOMO 离线学习的时间越久，SSP-MMC 引擎对你的个人记忆能力因子 (θ = %.2f) 拟合越精准。".format(bundle.personalMemoryFactor),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun DailyOverviewSubTab(bundle: StatisticsBundle) {
    val extColors = LocalFreeMomoColors.current
    var showNewVsReview by rememberSaveable { mutableStateOf(false) }
    val timeline = bundle.dailyTimeline
    val todayPoint: DailyStatPoint? = timeline.firstOrNull { it.isToday }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "近 4 天学习 · 未来 7 天复习预测",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ChoiceRow(
                        options = listOf(false, true),
                        selectedOption = showNewVsReview,
                        label = { if (it) "复习 / 新学" else "认知情况" },
                        onSelect = { showNewVsReview = it }
                    )

                    val maxTotal = timeline.maxOfOrNull { point ->
                        max(
                            point.masteredCount + point.knownCount + point.vagueCount + point.forgotCount,
                            point.reviewWordsCount + point.newWordsCount
                        ) + point.scheduledFutureDueCount
                    } ?: 0
                    val axisStep = max(10, maxTotal).let { (it - 1) / 5 + 1 }
                    val dueColor = MaterialTheme.colorScheme.outlineVariant

                    StudyChart(
                        dayLabels = timeline.map { point ->
                            point.label.replace("天前", "\n天前").replace("天后", "\n天后")
                        },
                        todayIndex = timeline.indexOfFirst { it.isToday },
                        axisWidth = 34.dp,
                        plotHeight = 270.dp,
                        yLabels = (5 downTo 0).map { (it * axisStep).toString() }
                    ) { slotWidth, top, height ->
                        val barWidth = slotWidth * 0.56f
                        timeline.forEachIndexed { index, point ->
                            val left = (index + 0.5f) * slotWidth - barWidth / 2
                            var bottom = top + height

                            fun drawSegment(count: Int, color: Color) {
                                if (count == 0) return
                                val segmentHeight = height * count.toFloat() / (axisStep * 5)
                                bottom -= segmentHeight
                                drawRect(color, topLeft = Offset(left, bottom), size = Size(barWidth, segmentHeight))
                            }

                            if (showNewVsReview) {
                                drawSegment(point.reviewWordsCount, extColors.feedbackKnown)
                                drawSegment(point.newWordsCount, extColors.feedbackVague)
                            } else {
                                drawSegment(point.masteredCount, extColors.feedbackMastered)
                                drawSegment(point.knownCount, extColors.feedbackKnown)
                                drawSegment(point.vagueCount, extColors.feedbackVague)
                                drawSegment(point.forgotCount, extColors.feedbackForgot)
                            }
                            drawSegment(point.scheduledFutureDueCount, dueColor)
                        }
                    }
                }
            }
        }

        item {
            val legend = if (showNewVsReview) {
                listOf(
                    extColors.feedbackKnown to "今日复习 ${todayPoint?.reviewWordsCount ?: 0}",
                    extColors.feedbackVague to "今日新学 ${todayPoint?.newWordsCount ?: 0}"
                )
            } else {
                listOf(
                    extColors.feedbackMastered to "今日熟知 ${todayPoint?.masteredCount ?: 0}",
                    extColors.feedbackKnown to "今日认识 ${todayPoint?.knownCount ?: 0}",
                    extColors.feedbackVague to "今日模糊 ${todayPoint?.vagueCount ?: 0}",
                    extColors.feedbackForgot to "今日忘记 ${todayPoint?.forgotCount ?: 0}"
                )
            } + listOf(
                MaterialTheme.colorScheme.outline to "今日待学 ${todayPoint?.scheduledFutureDueCount ?: 0}",
                MaterialTheme.colorScheme.secondary to "今日时长 ${formatDurationMinutes(todayPoint?.studyDurationMs ?: 0L)}"
            )
            Column(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                legend.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { (color, label) -> LegendRow(color, label, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

private fun futureDayLabel(day: Int): String = when (day) {
    0 -> "今天"
    1 -> "明天"
    2 -> "后天"
    else -> "$day\n天后"
}

@Composable
private fun StudyChart(
    dayLabels: List<String>,
    todayIndex: Int,
    axisWidth: Dp,
    plotHeight: Dp,
    yLabels: List<String>,
    plot: DrawScope.(slotWidth: Float, top: Float, height: Float) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val axisStyle = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp, lineHeight = 16.sp)
    val plotInset = with(LocalDensity.current) { (axisStyle.lineHeight / 2).toDp() }
    val chartHeight = plotHeight + plotInset * 2

    Row(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.width(axisWidth).height(chartHeight).padding(end = 5.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End
        ) {
            yLabels.forEach { label ->
                Text(label, style = axisStyle, color = colors.onSurfaceVariant, maxLines = 1)
            }
        }
        Canvas(modifier = Modifier.weight(1f).height(chartHeight)) {
            val top = plotInset.toPx()
            val height = plotHeight.toPx()
            val slotWidth = size.width / dayLabels.size.coerceAtLeast(1)
            dayLabels.indices.forEach { index ->
                if (index % 2 == 0) {
                    drawRect(
                        color = colors.surfaceVariant.copy(alpha = 0.28f),
                        topLeft = Offset(index * slotWidth, top),
                        size = Size(slotWidth, height)
                    )
                }
            }
            yLabels.indices.forEach { index ->
                val y = top + height * index / (yLabels.size - 1)
                drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y))
            }
            plot(slotWidth, top, height)
        }
    }

    Row(modifier = Modifier.fillMaxWidth().padding(start = axisWidth)) {
        dayLabels.forEachIndexed { index, label ->
            val isToday = index == todayIndex
            Box(
                modifier = Modifier.weight(1f).padding(horizontal = 1.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Text(
                    text = label,
                    style = axisStyle,
                    textAlign = TextAlign.Center,
                    color = if (isToday) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    modifier = Modifier
                        .background(if (isToday) colors.primaryContainer else Color.Transparent, RoundedCornerShape(4.dp))
                        .padding(vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun MemoryPersistenceSubTab(bundle: StatisticsBundle) {
    val dist = bundle.persistenceDistribution
    val extColors = LocalFreeMomoColors.current
    val totalLearned = (dist.shortTermCount + dist.mediumTermCount + dist.longTermCount + dist.masteredCount).coerceAtLeast(1)

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("已学词汇半衰期持久度层级", style = MaterialTheme.typography.titleMedium)
                    PersistenceBucketBar("熟知与永久记忆 (h ≥ 180天)", dist.masteredCount, totalLearned, extColors.feedbackMastered)
                    PersistenceBucketBar("长期稳固记忆 (21~180天)", dist.longTermCount, totalLearned, extColors.feedbackKnown)
                    PersistenceBucketBar("中期巩固记忆 (3~21天)", dist.mediumTermCount, totalLearned, extColors.feedbackVague)
                    PersistenceBucketBar("初记短期记忆 (< 3天)", dist.shortTermCount, totalLearned, extColors.feedbackForgot)
                    Text(
                        text = "累计记录复习事件：${bundle.totalReviewsLogged} 次 · 词库未学词量：${dist.unlearnedCount} 词",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PersistenceBucketBar(label: String, count: Int, total: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("$count 词", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { (count.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
            color = color,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun LegendRow(color: Color, text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}
