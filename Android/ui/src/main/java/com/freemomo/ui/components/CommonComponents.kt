package com.freemomo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.freemomo.ui.theme.LocalFreeMomoColors

@Composable
fun MetricPillBadge(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(containerColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun <T> ChoiceRow(
    options: List<T>,
    selectedOption: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            val selected = option == selectedOption
            Surface(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                shape = shape,
                color = if (selected) colors.primaryContainer else colors.surface,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                border = if (selected) null else BorderStroke(1.dp, colors.outlineVariant)
            ) {
                Box(
                    modifier = Modifier
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { onSelect(option) }
                        )
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label(option),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun buildHighlightedSentence(
    sentence: String,
    targetWord: String
): AnnotatedString {
    val highlightColor = LocalFreeMomoColors.current.exampleHighlight
    if (targetWord.isBlank()) return AnnotatedString(sentence)
    return buildAnnotatedString {
        append(sentence)
        val regex = Regex("\\b${Regex.escape(targetWord)}(?:s|es|ed|ing|er|est)?\\b", RegexOption.IGNORE_CASE)
        regex.findAll(sentence).forEach { match ->
            addStyle(
                style = SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold),
                start = match.range.first,
                end = match.range.last + 1
            )
        }
    }
}

fun formatDurationMinutes(durationMs: Long): String {
    val totalMinutes = (durationMs / 60_000L).coerceAtLeast(0L)
    return if (totalMinutes < 60L) {
        "${totalMinutes}m"
    } else {
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        "%d:%02d".format(hours, mins)
    }
}
