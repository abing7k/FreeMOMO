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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.freemomo.domain.model.DailyStatPoint
import com.freemomo.domain.model.StatisticsBundle
import com.freemomo.domain.repository.StatisticsRepository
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
        TabRow(selectedTabIndex = selectedTab) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(title) }
                )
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
    val gridColor = MaterialTheme.colorScheme.surfaceVariant

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier
                                .width(40.dp)
                                .height(340.dp)
                                .padding(top = 12.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End
                        ) {
                            for (step in 10 downTo 0) {
                                Text(
                                    text = "${step * 10}%",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Canvas(
                            modifier = Modifier
                                .weight(1f)
                                .height(340.dp)
                        ) {
                        val bottomPad = 24.dp.toPx()
                        val chartW = size.width - 12.dp.toPx()
                        val chartH = size.height - bottomPad - 12.dp.toPx()
                        val topPad = 12.dp.toPx()

                        // Horizontal 10% grid lines
                        for (step in 0..10) {
                            val y = topPad + chartH * (1f - step / 10f)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(chartW, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        fun plotCurve(points: List<Double>, color: Color) {
                            if (points.size < 2) return
                            val path = Path()
                            points.forEachIndexed { idx, v ->
                                val x = chartW * (idx.toFloat() / (points.size - 1).toFloat())
                                val y = topPad + chartH * (1f - v.toFloat().coerceIn(0f, 1f))
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(path = path, color = color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                            points.forEachIndexed { idx, v ->
                                val x = chartW * (idx.toFloat() / (points.size - 1).toFloat())
                                val y = topPad + chartH * (1f - v.toFloat().coerceIn(0f, 1f))
                                drawCircle(color = color, radius = 4.dp.toPx(), center = Offset(x, y))
                            }
                        }

                        plotCurve(bundle.ebbinghausCurve, ebbColor)
                        plotCurve(bundle.userForgettingCurve, userColor)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 40.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf("今天", "明天", "后天", "3天后", "5天后", "7天后", "10天后").forEachIndexed { idx, lbl ->
                            Surface(
                                color = if (idx == 0) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = lbl,
                                    fontSize = 11.sp,
                                    color = if (idx == 0) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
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
    val gridColor = MaterialTheme.colorScheme.surfaceVariant
    var showNewVsReview by rememberSaveable { mutableStateOf(false) }
    val timeline = bundle.dailyTimeline
    val todayPoint: DailyStatPoint? = timeline.firstOrNull { it.isToday }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("过去 4 天认知分布与未来 7 天待复习预测", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !showNewVsReview,
                                onClick = { showNewVsReview = false },
                                label = { Text("认知情况") }
                            )
                            FilterChip(
                                selected = showNewVsReview,
                                onClick = { showNewVsReview = true },
                                label = { Text("复习新学") }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    val maxTotal = max(
                        10,
                        timeline.maxOfOrNull {
                            max(
                                it.knownCount + it.vagueCount + it.forgotCount + it.masteredCount,
                                it.scheduledFutureDueCount
                            )
                        } ?: 10
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier
                                .width(32.dp)
                                .height(280.dp)
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End
                        ) {
                            for (step in 5 downTo 0) {
                                Text(
                                    text = (maxTotal * step / 5).toString(),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Canvas(
                            modifier = Modifier
                                .weight(1f)
                                .height(280.dp)
                        ) {
                        val barSlot = size.width / timeline.size.coerceAtLeast(1)
                        val barW = barSlot * 0.56f
                        val chartH = size.height - 16.dp.toPx()

                        for (step in 0..5) {
                            val y = chartH * (1f - step / 5f)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        timeline.forEachIndexed { idx, pt ->
                            val xLeft = idx * barSlot + (barSlot - barW) / 2f
                            var bottomY = chartH

                            fun drawSegment(count: Int, color: Color) {
                                if (count <= 0) return
                                val h = (count.toFloat() / maxTotal.toFloat()) * (chartH * 0.9f)
                                drawRect(
                                    color = color,
                                    topLeft = Offset(xLeft, bottomY - h),
                                    size = Size(barW, h)
                                )
                                bottomY -= h
                            }

                            if (!showNewVsReview) {
                                drawSegment(pt.masteredCount, extColors.feedbackMastered)
                                drawSegment(pt.knownCount, extColors.feedbackKnown)
                                drawSegment(pt.vagueCount, extColors.feedbackVague)
                                drawSegment(pt.forgotCount, extColors.feedbackForgot)
                            } else {
                                drawSegment(pt.reviewWordsCount, extColors.feedbackKnown)
                                drawSegment(pt.newWordsCount, extColors.feedbackVague)
                            }

                            if (pt.isToday || pt.isFuture) {
                                drawSegment(pt.scheduledFutureDueCount, Color(0xFFD5DCE0))
                            }
                        }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 32.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        timeline.forEach { pt ->
                            Text(
                                text = pt.label.take(2),
                                fontSize = 10.sp,
                                fontWeight = if (pt.isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (pt.isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Bottom 6-item Legend Summary matching Screenshot S04
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        LegendRow(extColors.feedbackMastered, "今日熟知: ${todayPoint?.masteredCount ?: 0}")
                        LegendRow(extColors.feedbackKnown, "今日认识: ${todayPoint?.knownCount ?: 0}")
                        LegendRow(extColors.feedbackVague, "今日模糊: ${todayPoint?.vagueCount ?: 0}")
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        LegendRow(extColors.feedbackForgot, "今日忘记: ${todayPoint?.forgotCount ?: 0}")
                        LegendRow(Color(0xFF9AA5AB), "今日待学: ${todayPoint?.scheduledFutureDueCount ?: 0}")
                        LegendRow(MaterialTheme.colorScheme.secondary, "今日时长: ${formatDurationMinutes(todayPoint?.studyDurationMs ?: 0L)}")
                    }
                }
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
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
private fun LegendRow(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}
