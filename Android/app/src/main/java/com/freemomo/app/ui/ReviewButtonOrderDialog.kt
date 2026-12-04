package com.freemomo.app.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.freemomo.algorithm.model.ReviewRating
import com.freemomo.domain.model.studyButtonLabel
import com.freemomo.ui.theme.LocalFreeMomoColors
import kotlin.math.roundToInt

@Composable
internal fun ReviewButtonOrderDialog(
    order: List<ReviewRating>,
    onDismiss: () -> Unit,
    onSave: (List<ReviewRating>) -> Unit
) {
    var draft by remember(order) { mutableStateOf(order) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("复习按钮顺序") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("左右拖动按钮，调整答题页的排列。")
                ReviewButtonOrderRow(draft, onMove = { rating, to ->
                    val from = draft.indexOf(rating)
                    if (from != to) draft = draft.toMutableList().apply { add(to, removeAt(from)) }
                })
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = { onSave(draft) }) { Text("保存") } }
    )
}

@Composable
private fun ReviewButtonOrderRow(order: List<ReviewRating>, onMove: (ReviewRating, Int) -> Unit) {
    val colors = LocalFreeMomoColors.current
    val currentOrder by rememberUpdatedState(order)
    val move by rememberUpdatedState(onMove)
    val gap = 8.dp
    var dragged by remember { mutableStateOf<ReviewRating?>(null) }
    var dragOrigin by remember { mutableIntStateOf(0) }
    var travel by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stride = with(LocalDensity.current) { ((maxWidth + gap) / order.size).toPx() }
        Row(
            Modifier.fillMaxWidth().pointerInput(stride) {
                detectHorizontalDragGestures(
                    onDragStart = { point ->
                        dragOrigin = (point.x / stride).toInt().coerceIn(currentOrder.indices)
                        dragged = currentOrder[dragOrigin]
                        travel = 0f
                    },
                    onDragEnd = { dragged = null },
                    onDragCancel = { dragged = null }
                ) { _, distance ->
                    dragged?.let { rating ->
                        travel += distance
                        val to = (dragOrigin + (travel / stride).roundToInt()).coerceIn(currentOrder.indices)
                        move(rating, to)
                    }
                }
            },
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            order.forEachIndexed { index, rating ->
                key(rating) {
                    val active = dragged == rating
                    val color = when (rating) {
                        ReviewRating.KNOWN -> colors.feedbackKnown
                        ReviewRating.VAGUE -> colors.feedbackVague
                        ReviewRating.FORGOT -> colors.feedbackForgot
                    }
                    Surface(
                        Modifier.weight(1f).zIndex(if (active) 1f else 0f)
                            .graphicsLayer { translationX = if (active) travel + (dragOrigin - index) * stride else 0f }
                            .semantics {
                                customActions = buildList {
                                    if (index > 0) add(CustomAccessibilityAction("向左移动") {
                                        onMove(rating, index - 1)
                                        true
                                    })
                                    if (index < order.lastIndex) add(CustomAccessibilityAction("向右移动") {
                                        onMove(rating, index + 1)
                                        true
                                    })
                                }
                            },
                        shape = RoundedCornerShape(8.dp),
                        color = color.copy(alpha = if (colors.isDark) 0.25f else 0.16f),
                        shadowElevation = if (active) 5.dp else 0.dp
                    ) {
                        Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            Text(rating.studyButtonLabel, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}
