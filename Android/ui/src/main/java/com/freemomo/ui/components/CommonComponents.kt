package com.freemomo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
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
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        )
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
