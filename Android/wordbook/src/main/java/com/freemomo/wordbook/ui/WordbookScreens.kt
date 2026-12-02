package com.freemomo.wordbook.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freemomo.domain.model.DuplicateStrategy
import com.freemomo.domain.model.ExportScope
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordMemorySnapshot
import com.freemomo.domain.model.WordbookCategory
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.domain.model.WordbookImportPreview
import com.freemomo.ui.components.buildHighlightedSentence
import com.freemomo.ui.theme.LocalFreeMomoColors
import com.freemomo.wordbook.WordbookViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordbookHubScreen(
    viewModel: WordbookViewModel,
    dueReviewsCount: Int,
    remainingNewCount: Int,
    onOpenWordDetail: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenMistakeBook: () -> Unit,
    onOpenMasteredList: () -> Unit,
    onStartStudy: () -> Unit
) {
    val books by viewModel.wordbooks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val importPreview by viewModel.importPreview.collectAsStateWithLifecycle()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val mistakes by viewModel.mistakes.collectAsStateWithLifecycle()
    val mastered by viewModel.mastered.collectAsStateWithLifecycle()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showQuotaDialog by remember { mutableStateOf(false) }
    var showTextImportDialog by remember { mutableStateOf(false) }
    var showAddWordDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var deleteConfirmBookId by remember { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMsg) {
        statusMsg?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) viewModel.previewImportFromUri(uri)
    }

    val activeBook = books.firstOrNull { it.id == settings.activeWordbookId } ?: books.firstOrNull()
    val extColors = LocalFreeMomoColors.current

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("词书与选词 (Books)") },
                actions = {
                    IconButton(onClick = { showAddWordDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "添加单词")
                    }
                    IconButton(onClick = { importFileLauncher.launch("*/*") }) {
                        Icon(Icons.Default.FileUpload, contentDescription = "导入词书文件")
                    }
                    IconButton(onClick = { showExportDialog = true }) {
                        Icon(Icons.Default.FileDownload, contentDescription = "导出词书")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .testTag("wordbook_hub_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search Bar matching Screenshot S02
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        viewModel.search(it)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("word_search_input"),
                    placeholder = { Text("搜索英文单词或中文释义...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            }

            if (searchQuery.isNotBlank()) {
                items(searchResults, key = { it.word.id }) { snap ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenWordDetail(snap.word.id) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(snap.word.word, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (snap.word.phoneticUs.isNotBlank()) "[${snap.word.phoneticUs}]" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = snap.word.chineseDefinition.lines().firstOrNull().orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                // Daily Quota & Study Mode Row matching Screenshot S02
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(2.2f)
                                .clickable { showQuotaDialog = true }
                                .testTag("card_daily_quota")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "${settings.dailyNewWordsGoal}",
                                        fontSize = 28.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text("每日新词量", style = MaterialTheme.typography.labelMedium)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "无每日上限 · 点击自由调整每日新词、最大复习量与穿插比例",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { viewModel.cycleStudyMode() }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = settings.studyMode.label,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text("记忆模式", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                // 3 Queue Status Chips matching Screenshot S02
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onStartStudy() }
                        ) {
                            Text(
                                text = "待复习 $dueReviewsCount",
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onStartStudy() }
                        ) {
                            Text(
                                text = "待新学 $remainingNewCount",
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                        Button(
                            onClick = onStartStudy,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = extColors.feedbackForgot),
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Text("新词待学 ${activeBook?.unlearnedWords ?: 0}", color = Color.White)
                        }
                    }
                }

                // Current Active Wordbook Progress Card matching Screenshot S02
                if (activeBook != null) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(activeBook.name, style = MaterialTheme.typography.titleMedium)
                                val ratio = if (activeBook.totalWords > 0) {
                                    activeBook.learnedWords.toFloat() / activeBook.totalWords.toFloat()
                                } else 0f
                                LinearProgressIndicator(
                                    progress = { ratio.coerceIn(0f, 1f) },
                                    color = extColors.feedbackVague,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                                Text(
                                    text = "已学 ${activeBook.learnedWords}  |  不熟 ${activeBook.unfamiliarWords}  |  未学 ${activeBook.unlearnedWords}  |  ${activeBook.learnedWords}/${activeBook.totalWords}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "按每日 ${settings.dailyNewWordsGoal} 新词计算，预计还需 ${activeBook.estimatedDaysToFinish(settings.dailyNewWordsGoal)} 天完成",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Selected Words Quick Collections Card (Favorites / MistakeBook / Mastered)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("分类词表与强化本", style = MaterialTheme.typography.titleMedium)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = onOpenFavorites, modifier = Modifier.weight(1f)) {
                                    Text("收藏夹 (${favorites.size})")
                                }
                                OutlinedButton(onClick = onOpenMistakeBook, modifier = Modifier.weight(1f)) {
                                    Text("生词本 (${mistakes.size})")
                                }
                                OutlinedButton(onClick = onOpenMasteredList, modifier = Modifier.weight(1f)) {
                                    Text("已熟知 (${mastered.size})")
                                }
                            }
                        }
                    }
                }

                // Word Library Header & Import Toolbar
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                        ) {
                            Text(
                                text = "Word library · 开放与自定义词库",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        Row {
                            TextButton(onClick = { showTextImportDialog = true }) {
                                Text("+ 文本/CSV导入")
                            }
                            TextButton(onClick = { importFileLauncher.launch("*/*") }) {
                                Text("+ 文件导入")
                            }
                        }
                    }
                }

                // All Built-in & Imported Wordbooks
                items(books, key = { it.id }) { book ->
                    val isSelected = book.id == activeBook?.id
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectActiveWordbook(book.id) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = book.category.badgeLetter,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(book.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${book.category.displayName} · 共 ${book.totalWords} 词 · 已学 ${book.learnedWords}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Text(
                                    text = "当前在学",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else if (!book.isBuiltIn) {
                                IconButton(onClick = { deleteConfirmBookId = book.id }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "删除词书")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQuotaDialog) {
        DailyQuotaDialog(
            initialNewGoal = settings.dailyNewWordsGoal,
            initialUnlimitedReviews = settings.unlimitedDailyReviews,
            initialMaxReviews = settings.maxDailyReviews,
            onDismiss = { showQuotaDialog = false },
            onSave = { newGoal, unlim, maxRev ->
                viewModel.updateDailyQuota(newGoal, unlim, maxRev)
                showQuotaDialog = false
            }
        )
    }

    if (showTextImportDialog) {
        PasteImportDialog(
            onDismiss = { showTextImportDialog = false },
            onPreview = { name, ext, raw ->
                showTextImportDialog = false
                viewModel.previewImportFromPastedText(name, ext, raw)
            }
        )
    }

    if (showAddWordDialog) {
        AddCustomWordDialog(
            onDismiss = { showAddWordDialog = false },
            onSave = { sp, ph, zh, exEn, exZh ->
                viewModel.addCustomWord(sp, ph, zh, exEn, exZh)
                showAddWordDialog = false
            }
        )
    }

    if (showExportDialog) {
        ExportWordbookDialog(
            activeWordbookId = activeBook?.id,
            onDismiss = { showExportDialog = false },
            onExport = { scope, fmt ->
                viewModel.exportWordbookToAppFile(scope, fmt, activeBook?.id)
                showExportDialog = false
            }
        )
    }

    importPreview?.let { preview ->
        ImportPreviewConfirmDialog(
            preview = preview,
            onDismiss = viewModel::dismissImportPreview,
            onConfirm = { name, cat, strategy ->
                viewModel.commitImportPreview(name, cat, strategy)
            }
        )
    }

    deleteConfirmBookId?.let { targetBookId ->
        AlertDialog(
            onDismissRequest = { deleteConfirmBookId = null },
            title = { Text("移除自定义词书") },
            text = { Text("移除词书仅删除词书目录关联，你在该词书中产生的所有单词记忆半衰期与复习历史记录将被 100% 完整保留。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteWordbook(targetBookId)
                        deleteConfirmBookId = null
                    }
                ) { Text("确认移除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmBookId = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun DailyQuotaDialog(
    initialNewGoal: Int,
    initialUnlimitedReviews: Boolean,
    initialMaxReviews: Int,
    onDismiss: () -> Unit,
    onSave: (Int, Boolean, Int) -> Unit
) {
    var newGoalText by remember { mutableStateOf(initialNewGoal.toString()) }
    var unlimited by remember { mutableStateOf(initialUnlimitedReviews) }
    var maxReviewsText by remember { mutableStateOf(initialMaxReviews.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义每日学习量（无额度上限）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = newGoalText,
                    onValueChange = { newGoalText = it.filter(Char::isDigit) },
                    label = { Text("每日新词数量（如 20 / 100 / 500）") },
                    singleLine = true
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("不限制每日最大复习词数")
                    Switch(checked = unlimited, onCheckedChange = { unlimited = it })
                }
                if (!unlimited) {
                    OutlinedTextField(
                        value = maxReviewsText,
                        onValueChange = { maxReviewsText = it.filter(Char::isDigit) },
                        label = { Text("每日最大待复习数量") },
                        singleLine = true
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        newGoalText.toIntOrNull() ?: 30,
                        unlimited,
                        maxReviewsText.toIntOrNull() ?: 500
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun PasteImportDialog(
    onDismiss: () -> Unit,
    onPreview: (String, String, String) -> Unit
) {
    var bookName by remember { mutableStateOf("我的导入词书") }
    var ext by remember { mutableStateOf("csv") }
    var content by remember {
        mutableStateOf("word,translation,phonetic,example_en,example_zh\nserendipity,[名] 意外发现珍宝的运气,ˌserənˈdɪpəti,Finding this open-source app was pure serendipity.,发现这款开源应用纯属意外之喜。")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入自定义词书 (CSV / JSON / TXT)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = bookName,
                    onValueChange = { bookName = it },
                    label = { Text("词书名称") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("csv", "json", "txt").forEach { f ->
                        FilterChip(
                            selected = ext == f,
                            onClick = { ext = f },
                            label = { Text(f.uppercase()) }
                        )
                    }
                }
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("词书文本内容") },
                    minLines = 5,
                    maxLines = 8
                )
            }
        },
        confirmButton = {
            Button(onClick = { onPreview(bookName, ext, content) }) {
                Text("生成校验预览")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ImportPreviewConfirmDialog(
    preview: WordbookImportPreview,
    onDismiss: () -> Unit,
    onConfirm: (String, WordbookCategory, DuplicateStrategy) -> Unit
) {
    var customName by remember { mutableStateOf(preview.suggestedBookName) }
    var strategy by remember { mutableStateOf(DuplicateStrategy.MERGE_MISSING_FIELDS) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("词书导入校验预览") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("确认词书名") },
                    singleLine = true
                )
                Text(
                    text = "检测格式：${preview.detectedFormat.name} · 编码：${preview.detectedCharset}\n" +
                        "有效词条：${preview.validWords.size} 词 · 重复词条：${preview.duplicateWordsCount} 词 · 异常行：${preview.invalidRows.size}",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (preview.invalidRows.isNotEmpty()) {
                    Text(
                        text = "错误报告示例：${preview.invalidRows.take(3).joinToString("；")}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                DuplicateStrategy.entries.forEach { st ->
                    FilterChip(
                        selected = strategy == st,
                        onClick = { strategy = st },
                        label = { Text(st.label) }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = preview.validWords.isNotEmpty(),
                onClick = { onConfirm(customName, WordbookCategory.CUSTOM, strategy) }
            ) { Text("确认导入 (${preview.validWords.size} 词)") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun AddCustomWordDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit
) {
    var word by remember { mutableStateOf("") }
    var phonetic by remember { mutableStateOf("") }
    var zh by remember { mutableStateOf("") }
    var exEn by remember { mutableStateOf("") }
    var exZh by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增自定义词条") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = word, onValueChange = { word = it }, label = { Text("英文单词 *") }, singleLine = true)
                OutlinedTextField(value = phonetic, onValueChange = { phonetic = it }, label = { Text("音标 (可选)") }, singleLine = true)
                OutlinedTextField(value = zh, onValueChange = { zh = it }, label = { Text("中文释义 *") })
                OutlinedTextField(value = exEn, onValueChange = { exEn = it }, label = { Text("英文例句 (可选)") })
                OutlinedTextField(value = exZh, onValueChange = { exZh = it }, label = { Text("例句译文 (可选)") })
            }
        },
        confirmButton = {
            Button(
                enabled = word.isNotBlank() && zh.isNotBlank(),
                onClick = { onSave(word, phonetic, zh, exEn, exZh) }
            ) { Text("保存单词") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ExportWordbookDialog(
    activeWordbookId: String?,
    onDismiss: () -> Unit,
    onExport: (ExportScope, WordbookImportFormat) -> Unit
) {
    var scope by remember { mutableStateOf(ExportScope.SINGLE_WORDBOOK) }
    var format by remember { mutableStateOf(WordbookImportFormat.JSON) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导出词书与学习集合") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("选择导出范围：", style = MaterialTheme.typography.labelMedium)
                ExportScope.entries.chunked(2).forEach { rowScopes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowScopes.forEach { sc ->
                            FilterChip(
                                selected = scope == sc,
                                onClick = { scope = sc },
                                label = { Text(sc.label) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("选择导出格式：", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        WordbookImportFormat.JSON,
                        WordbookImportFormat.CSV,
                        WordbookImportFormat.TXT,
                        WordbookImportFormat.ZIP
                    ).forEach { fmt ->
                        FilterChip(
                            selected = format == fmt,
                            onClick = { format = fmt },
                            label = { Text(fmt.name) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onExport(scope, format) }) { Text("立即导出") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordDetailScreen(
    wordId: String,
    viewModel: WordbookViewModel,
    onBack: () -> Unit
) {
    val snap by viewModel.wordDetail.collectAsStateWithLifecycle()
    val history by viewModel.wordHistory.collectAsStateWithLifecycle()
    var noteDraft by remember(snap?.word?.customNote) { mutableStateOf(snap?.word?.customNote.orEmpty()) }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(wordId) {
        viewModel.loadWordDetail(wordId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(snap?.word?.word ?: "单词详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    val cur = snap
                    if (cur != null) {
                        IconButton(onClick = { viewModel.toggleFavorite(cur.word.id) }) {
                            Icon(
                                imageVector = if (cur.isFavorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = "收藏"
                            )
                        }
                        IconButton(onClick = { viewModel.toggleMastered(cur.word.id, !cur.isMastered) }) {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = "标熟",
                                tint = if (cur.isMastered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        val detail = snap
        if (detail == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("正在加载词条详情...")
            }
        } else {
            val w: VocabularyWord = detail.word
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(w.word, style = MaterialTheme.typography.displaySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = { viewModel.speak(w.word, uk = true) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("英 [${w.phoneticUk.ifBlank { w.phoneticUs }}]")
                                }
                                OutlinedButton(onClick = { viewModel.speak(w.word, uk = false) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("美 [${w.phoneticUs.ifBlank { w.phoneticUk }}]")
                                }
                            }
                            Text(w.chineseDefinition, style = MaterialTheme.typography.titleMedium)
                            if (w.englishDefinition.isNotBlank()) {
                                Text(w.englishDefinition, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                // SSP-MMC Memory State Card
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("SSP-MMC 记忆引擎状态", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "当前半衰期：%.2f 天  ·  动态难度：D%d  ·  熟练度：%d%%".format(
                                    detail.halfLifeDays,
                                    detail.effectiveDifficulty,
                                    detail.masteryLevel
                                ),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "累计复习：${detail.repetitions} 次  ·  遗忘次数：${detail.lapses} 次  ·  当前回忆率：${(detail.recallProbability * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            detail.nextReviewAtEpochMs?.let { dueMs ->
                                Text(
                                    text = "下次最佳复习时间：${fmt.format(Date(dueMs))}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                if (w.examples.isNotEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("双语例句", style = MaterialTheme.typography.titleMedium)
                                w.examples.forEach { ex ->
                                    Column {
                                        Text(buildHighlightedSentence(ex.english, ex.highlightWord.ifBlank { w.word }))
                                        Text(ex.chinese, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                if (w.rootsAndAffixes.isNotBlank() || w.phrases.isNotEmpty() || w.inflections.isNotBlank()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("词根助记 · 短语 · 变形", style = MaterialTheme.typography.titleMedium)
                                if (w.rootsAndAffixes.isNotBlank()) Text("词源：${w.rootsAndAffixes}")
                                w.phrases.forEach { ph -> Text("短语：${ph.phrase} — ${ph.meaning}") }
                                if (w.inflections.isNotBlank()) Text("词形：${w.inflections}")
                            }
                        }
                    }
                }

                // Editable Custom Note
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("个人助记笔记", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = noteDraft,
                                onValueChange = { noteDraft = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("记录你自己的联想、真题出处或易混辨析...") }
                            )
                            Button(
                                onClick = { viewModel.saveCustomNote(w.id, noteDraft) },
                                modifier = Modifier.align(Alignment.End)
                            ) { Text("保存笔记") }
                        }
                    }
                }

                if (history.isNotEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("复习历史追踪 (${history.size})", style = MaterialTheme.typography.titleMedium)
                                history.take(15).forEach { h ->
                                    HorizontalDivider()
                                    Text(
                                        text = "${fmt.format(Date(h.reviewedAtEpochMs))} · ${h.rating.name} · 半衰期 %.1fd · 排期 ${h.scheduledIntervalDays}d".format(h.halfLifeAfterDays),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordCollectionScreen(
    title: String,
    items: List<WordMemorySnapshot>,
    isMistakeBook: Boolean,
    onBack: () -> Unit,
    onOpenWordDetail: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onRemoveItem: ((String) -> Unit)? = null,
    onStartMistakeDrill: (() -> Unit)? = null,
    onExportCollection: (() -> Unit)? = null
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("$title (${items.size})") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (onExportCollection != null && items.isNotEmpty()) {
                        IconButton(onClick = onExportCollection) {
                            Icon(Icons.Default.FileDownload, contentDescription = "导出该词表")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (isMistakeBook && items.isNotEmpty() && onStartMistakeDrill != null) {
                Button(
                    onClick = onStartMistakeDrill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    Text("开始生词本强化消灭训练 (${items.size} 词)")
                }
            }

            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("当前列表暂无单词", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items, key = { it.word.id }) { snap ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenWordDetail(snap.word.id) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(snap.word.word, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = snap.word.chineseDefinition.lines().firstOrNull().orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "半衰期 %.1fd · 遗忘 ${snap.lapses} 次".format(snap.halfLifeDays),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = { onSpeak(snap.word.word) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "发音")
                                }
                                if (onRemoveItem != null) {
                                    IconButton(onClick = { onRemoveItem(snap.word.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "移除")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
