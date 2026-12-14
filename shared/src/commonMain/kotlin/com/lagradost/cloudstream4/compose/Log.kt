package com.lagradost.cloudstream4.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream4.state.LogLevel


@Composable
private fun highlightedText(text: String, query: String): AnnotatedString {
    if (query.isBlank()) return AnnotatedString(text)
    val bg = MaterialTheme.colorScheme.primary
    val fg = MaterialTheme.colorScheme.onPrimary
    return buildAnnotatedString {
        var startIndex = 0
        while (startIndex < text.length) {
            val matchIndex = text.indexOf(query, startIndex = startIndex, ignoreCase = true)
            if (matchIndex == -1) {
                append(text.substring(startIndex))
                break
            }
            append(text.substring(startIndex, matchIndex))
            withStyle(SpanStyle(background = bg, color = fg, fontWeight = FontWeight.Bold)) {
                append(text.substring(matchIndex, matchIndex + query.length))
            }
            startIndex = matchIndex + query.length
        }
    }
}

@Composable
fun LogBoxWhite(text: String, highlight: String = "") {
    Text(
        text = highlightedText(text, highlight),
        modifier = Modifier
            .padding(2.dp)
            .rounded()
            .background(MaterialTheme.colorScheme.onBackground)
            .padding(4.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    )
}


@Composable
fun LogBoxBlack(text: String, highlight: String = "") {
    Text(
        text = highlightedText(text, highlight),
        modifier = Modifier
            .padding(2.dp)
            .rounded()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        color = MaterialTheme.colorScheme.onBackground
    )
}


@Composable
fun LogText(
    level: LogLevel?,
    message: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlight: String = ""
) {
    val color = level?.color ?: Color.Transparent
    Row(
        modifier = modifier
            .height(IntrinsicSize.Min)
            .fillMaxWidth()
            .rounded()
            .clickable(onClick = onClick)
            .padding(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(4.dp)
                .circle()
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = highlightedText(message, highlight),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 14.sp,
            lineHeight = 15.sp,
        )
    }
}

