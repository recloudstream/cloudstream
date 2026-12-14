package com.lagradost.cloudstream3.ui.settings.logcat

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequester.Companion.FocusRequesterFactory.component1
import androidx.compose.ui.focus.FocusRequester.Companion.FocusRequesterFactory.component2
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.UIHelper.clipboardHelper
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import com.lagradost.cloudstream3.utils.txt
import com.lagradost.cloudstream4.compose.BlackButton
import com.lagradost.cloudstream4.compose.LogBoxBlack
import com.lagradost.cloudstream4.compose.LogBoxWhite
import com.lagradost.cloudstream4.compose.LogText
import com.lagradost.cloudstream4.compose.WhiteButton
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.lang.System.currentTimeMillis
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


@Composable
fun LogcatDialog(dismiss: () -> Unit) {
    val list = remember { mutableStateOf(persistentListOf<LogcatItem>()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    LaunchedEffect(dismiss) {
        try {
            isLoading = true

            // https://developer.android.com/studio/command-line/logcat
            val process = Runtime.getRuntime().exec("logcat --binary -d")
            val items = arrayListOf<LogcatItem>()
            LogcatBinaryParser(process.inputStream).use { parser ->
                while (true) {
                    val item = parser.parseItem() ?: break
                    items.add(item)
                }
            }

            list.value = items.toPersistentList()
        } catch (e: Exception) {
            logError(e) // kinda ironic
        } finally {
            isLoading = false
        }
    }
    val filteredList = remember(list.value, searchQuery) {
        if (searchQuery.isBlank()) {
            list.value
        } else {
            list.value.filter { item ->
                item.message.contains(searchQuery, ignoreCase = true) ||
                        item.tag.contains(searchQuery, ignoreCase = true) ||
                        item.level?.identifier?.contains(searchQuery, ignoreCase = true) == true
            }.toPersistentList()
        }
    }
    val (dismissFocus, confirmFocus) = remember { FocusRequester.createRefs() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.background,
        onDismissRequest = dismiss,
                title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = stringResource(R.string.log_cat))

                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 14.dp),
                    decorationBox = { innerTextField ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search...",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        fontSize = 14.sp
                                    )
                                }
                                innerTextField()
                            }
                            if (searchQuery.isNotEmpty()) {
                                Text(
                                    text = "✕",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 14.sp,
                                    modifier = Modifier
                                        .clickable { searchQuery = "" }
                                        .padding(start = 6.dp)
                                )
                            }
                        }
                    }
                )
            }
        },

        text = {
            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.onBackground,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            LazyColumn(
                modifier = Modifier.focusProperties {
                    start = dismissFocus
                    end = confirmFocus
                }
            ) {
                                items(items = filteredList, key = { item -> item.uuid }) { item ->
                    LogcatItem(
                        item = item,
                        searchQuery = searchQuery,
                        modifier = Modifier.focusProperties {
                            start = dismissFocus
                            end = confirmFocus
                        }
                    )
                }
            }
        },
        confirmButton = {
            WhiteButton(
                text = stringResource(R.string.sort_save),
                modifier = Modifier.focusRequester(confirmFocus)
            ) {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        val date = SimpleDateFormat("yyyy_MM_dd_HH_mm", Locale.getDefault()).format(
                            Date(currentTimeMillis())
                        )
                        var fileStream: OutputStream?
                        try {
                            fileStream = VideoDownloadManager.setupStream(
                                context,
                                "logcat_${date}",
                                null,
                                "txt",
                                false
                            ).openNew()
                            fileStream.bufferedWriter()
                                .use { writer ->
                                    filteredList.forEach {
                                        writer.write(it.toString())
                                        writer.write("\n\n")
                                    }
                                }
                            dismiss()
                        } catch (t: Throwable) {
                            logError(t)
                            showToast(t.message)
                        }
                    }
                }
            }

            WhiteButton(text = stringResource(R.string.sort_copy)) {
                clipboardHelper(
                    txt("Logcat"),
                    filteredList.joinToString(separator = "\n\n") { it.toString() }
                )
            }
            WhiteButton(text = stringResource(R.string.sort_clear)) {
                try {
                    Runtime.getRuntime().exec("logcat -c")
                } catch (t: Throwable) {
                    logError(t)
                }
                dismiss()
            }
        },
        dismissButton = {
            BlackButton(
                text = stringResource(R.string.sort_close),
                onClick = dismiss,
                modifier = Modifier.focusRequester(dismissFocus)
            )
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    )
}

@Composable
fun LogcatItem(
    item: LogcatItem,
    searchQuery: String = "",
    modifier: Modifier = Modifier
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        item.level?.identifier?.let { value ->
            LogBoxWhite(value, highlight = searchQuery)
        }
        LogBoxBlack(item.date.toHumanReadable())
        LogBoxBlack(item.tag, highlight = searchQuery)
    }

    LogText(
        level = item.level,
        message = item.message,
        modifier = modifier,
        highlight = searchQuery,
        onClick = { clipboardHelper(txt("Logcat"), item.toString()) }
    )
}
