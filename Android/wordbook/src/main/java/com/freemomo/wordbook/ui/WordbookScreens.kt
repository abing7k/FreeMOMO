package com.freemomo.wordbook.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freemomo.domain.model.DuplicateStrategy
import com.freemomo.domain.model.ExportScope
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordMemorySnapshot
import com.freemomo.domain.model.WordbookCategory
import com.freemomo.domain.model.WordbookSummary
import com.freemomo.core.time.StudyDayCalculator
import java.time.Instant
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.domain.model.WordbookImportPreview
import com.freemomo.ui.components.ChoiceRow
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
    newWordSlots: Int,
    averageNewWords: Double,
    onStartReview: () -> Unit,
    onStartNew: () -> Unit,
    onRelearnBook: (String, Boolean) -> Unit,
    onOpenWordDetail: (String) -> Unit
) {
    val books by viewModel.wordbooks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val importPreview by viewModel.importPreview.collectAsStateWithLifecycle()
    val statusMsg by viewModel.statusMessage.collectAsStateWithLifecycle()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var expandedFolders by rememberSaveable { mutableStateOf(setOf("大学英语", "雅思", "牛津词汇", "自定义词书")) }
    var showActions by remember { mutableStateOf(false) }
    var catalogBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectionBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedWordsFilter by rememberSaveable { mutableStateOf<WordSelectionFilter?>(null) }
    val libraryScroll = rememberLazyListState()
    var addWords by rememberSaveable { mutableStateOf(false) }
    var relearnBookId by rememberSaveable { mutableStateOf<String?>(null) }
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

    val activeBook = books.firstOrNull { it.id == settings.activeWordbookId }
    val groupedBooks = remember(books) {
        books.groupBy { book ->
            when (book.category) {
                WordbookCategory.CET4,
                WordbookCategory.CET6,
                WordbookCategory.KAOYAN,
                WordbookCategory.GRE,
                WordbookCategory.GMAT -> "大学英语"
                WordbookCategory.IELTS,
                WordbookCategory.TOEFL -> "雅思"
                WordbookCategory.OXFORD -> "牛津词汇"
                WordbookCategory.CUSTOM -> "自定义词书"
            }
        }.entries.toList()
    }
    val catalogBook = books.firstOrNull { it.id == catalogBookId }
    val selectionBook = activeBook?.takeIf { it.id == selectionBookId }
    LaunchedEffect(settings.updatedAtEpochMs, settings.activeWordbookId, selectionBookId) {
        if (settings.updatedAtEpochMs > 0L && selectionBookId != null &&
            selectionBookId != settings.activeWordbookId) {
            selectionBookId = null
        }
    }

    if (catalogBook != null) {
        androidx.compose.runtime.key(catalogBook.id) {
            WordbookCatalogScreen(
                book = catalogBook,
                viewModel = viewModel,
                onOpenWordDetail = onOpenWordDetail,
                onBack = { catalogBookId = null }
            )
        }
        return
    }
    if (selectedWordsFilter != null || selectionBook != null) {
        androidx.compose.runtime.key(selectionBook?.id) {
            WordSelectionScreen(
                book = selectionBook,
                initialFilter = selectedWordsFilter ?: WordSelectionFilter.UNSELECTED,
                todaySelectionLimit = newWordSlots,
                dayRolloverHour = settings.dayRolloverHour,
                activeWordbookId = settings.activeWordbookId,
                viewModel = viewModel,
                onOpenWordDetail = onOpenWordDetail,
                onBack = {
                    selectedWordsFilter = null
                    selectionBookId = null
                }
            )
        }
        return
    }
    if (addWords && activeBook != null) {
        var random by rememberSaveable(activeBook.id) { mutableStateOf(settings.randomAutoSelection) }
        AlertDialog(
            onDismissRequest = { addWords = false },
            title = { Text("添加新词") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (newWordSlots > 0) "从《${activeBook.name}》自动选入 $newWordSlots 个新词。"
                        else "当前没有可自动加入的新词。可以调整这本书的待新学顺序。"
                    )
                    ChoiceRow(
                        listOf(false, true), random, { if (it) "随机" else "按词书顺序" }
                    ) { random = it }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    addWords = false
                    selectionBookId = activeBook.id
                }) { Text("手动选词") }
            },
            confirmButton = {
                TextButton(
                    enabled = newWordSlots > 0 || remainingNewCount > 0,
                    onClick = {
                        addWords = false
                        viewModel.automaticallySelectWords(activeBook.id, random) {}
                    }
                ) { Text(if (newWordSlots > 0) "自动选词" else "应用顺序") }
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Books", style = MaterialTheme.typography.titleLarge) },
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    Box {
                        IconButton(onClick = { showActions = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "词书操作")
                        }
                        DropdownMenu(expanded = showActions, onDismissRequest = { showActions = false }) {
                            DropdownMenuItem(text = { Text("添加单词") }, onClick = {
                                showActions = false
                                showAddWordDialog = true
                            })
                            DropdownMenuItem(text = { Text("文本 / CSV 导入") }, onClick = {
                                showActions = false
                                showTextImportDialog = true
                            })
                            DropdownMenuItem(text = { Text("文件导入") }, onClick = {
                                showActions = false
                                importFileLauncher.launch("*/*")
                            })
                            DropdownMenuItem(text = { Text("导出词书") }, onClick = {
                                showActions = false
                                showExportDialog = true
                            })
                            if (activeBook?.isBuiltIn == false) {
                                DropdownMenuItem(text = { Text("删除当前词书") }, onClick = {
                                    showActions = false
                                    deleteConfirmBookId = activeBook.id
                                })
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            state = libraryScroll,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .testTag("wordbook_hub_screen"),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Search Bar matching Screenshot S02
            item {
                TextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        viewModel.search(it)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("word_search_input"),
                    placeholder = { Text("搜索单词或释义", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(6.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    )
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
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { showQuotaDialog = true },
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.weight(2.6f).fillMaxHeight().testTag("card_daily_quota")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        settings.dailyNewWordsGoal.toString(),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(if (settings.combinedDailyGoal) "每日学习量" else "每日新词目标", style = MaterialTheme.typography.labelSmall)
                                }
                                Text(
                                    "每日学习量 = 当日复习 + 当日新学",
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        WordbookActionTile(
                            label = "记忆模式", value = settings.studyMode.label,
                            onClick = viewModel::cycleStudyMode, modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QueueTile("待复习", dueReviewsCount, onStartReview, Modifier.weight(1f).fillMaxHeight())
                        QueueTile("待新学", remainingNewCount, onStartNew, Modifier.weight(1f).fillMaxHeight())
                        QueueTile(
                            "新词待选", if (activeBook == null) 0 else newWordSlots, { addWords = true },
                            Modifier.weight(1.6f).fillMaxHeight(), accent = true, enabled = activeBook != null
                        )
                    }
                }

                if (books.isNotEmpty() || remainingNewCount > 0) {
                    item {
                        Surface(shape = RoundedCornerShape(6.dp)) {
                            Column {
                                if (activeBook != null) {
                                    ActiveBookProgress(activeBook, settings.estimatedNewWordsPerDay(averageNewWords, dueReviewsCount))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable { selectedWordsFilter = WordSelectionFilter.SELECTED }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("已选单词", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "全部 · 今日 · 顽固 · 熟知 · 暂停 · 待新学",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Surface(shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Word library",
                                modifier = Modifier.background(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
                                ).padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            IconButton(onClick = { importFileLauncher.launch("*/*") }) {
                                Icon(Icons.Default.Add, contentDescription = "导入词书文件")
                            }
                        }
                    }
                }

                groupedBooks.forEach { (folderName, folderBooks) ->
                    item(key = "folder:$folderName") {
                        val expanded = folderName in expandedFolders
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        expandedFolders = if (expanded) expandedFolders - folderName
                                        else expandedFolders + folderName
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = if (expanded) "收起$folderName" else "展开$folderName",
                                    modifier = Modifier.rotate(if (expanded) 90f else 0f),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(folderName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Text("${folderBooks.size} 本", style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (folderName in expandedFolders) {
                        items(folderBooks, key = { it.id }) { book ->
                            val isSelected = book.id == activeBook?.id
                            var bookMenu by remember { mutableStateOf(false) }
                            Surface(
                                onClick = { catalogBookId = book.id },
                                modifier = Modifier.fillMaxWidth().padding(start = 18.dp),
                                shape = RoundedCornerShape(6.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.size(30.dp)
                                            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(book.category.badgeLetter, style = MaterialTheme.typography.labelMedium)
                                    }
                                    Text(
                                        "${book.name} (${book.totalWords})",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text("${book.selectedWords}/${book.totalWords}", style = MaterialTheme.typography.labelSmall)
                                    Box {
                                        IconButton(onClick = { bookMenu = true }) {
                                            Icon(Icons.Default.MoreVert, "词书操作：${book.name}")
                                        }
                                        DropdownMenu(expanded = bookMenu, onDismissRequest = { bookMenu = false }) {
                                            DropdownMenuItem(
                                                text = { Text(if (isSelected) "当前学习词书" else "学此词书") },
                                                enabled = !isSelected,
                                                onClick = {
                                                    bookMenu = false
                                                    viewModel.selectActiveWordbook(book.id)
                                                }
                                            )
                                            if (isSelected) {
                                                DropdownMenuItem(text = { Text("重背此书") }, enabled = book.totalWords > 0, onClick = {
                                                    bookMenu = false
                                                    relearnBookId = book.id
                                                })
                                            }
                                            if (!book.isBuiltIn) {
                                                DropdownMenuItem(text = { Text("删除词书") }, onClick = {
                                                    bookMenu = false
                                                    deleteConfirmBookId = book.id
                                                })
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
    }

    activeBook?.takeIf { it.id == relearnBookId }?.let { book ->
        var random by rememberSaveable(book.id) { mutableStateOf(settings.randomAutoSelection) }
        AlertDialog(
            onDismissRequest = { relearnBookId = null },
            title = { Text("重背此书") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("重新背《${book.name}》全书 ${book.totalWords} 个词。答题会更新复习计划，并保留之前的学习记录。")
                    ChoiceRow(listOf(false, true), random, { if (it) "随机" else "按词书顺序" }) { random = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    relearnBookId = null
                    onRelearnBook(book.id, random)
                }) { Text("开始重背") }
            },
            dismissButton = { TextButton(onClick = { relearnBookId = null }) { Text("取消") } }
        )
    }

    if (showQuotaDialog) {
        DailyQuotaDialog(
            initialNewGoal = settings.dailyNewWordsGoal,
            combinedGoal = settings.combinedDailyGoal,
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
private fun QueueTile(
    label: String,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier,
    accent: Boolean = false,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = if (accent && enabled) LocalFreeMomoColors.current.feedbackForgot else colors.surface,
        contentColor = if (accent && enabled) Color.White else colors.onSurface,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("$label $count", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ActiveBookProgress(book: WordbookSummary, dailyNewWords: Int) {
    val colors = MaterialTheme.colorScheme
    val extColors = LocalFreeMomoColors.current
    val segments = listOf(
        Triple("一般", book.generalWords, extColors.feedbackVague),
        Triple("不熟", book.unfamiliarWords, extColors.feedbackForgot),
        Triple("熟知", book.masteredWords, colors.primary),
        Triple("暂停", book.suspendedWords, colors.outline),
        Triple("待新学", book.pendingSelectedWords, extColors.feedbackKnown),
        Triple("未选", book.unselectedWords, colors.surfaceVariant)
    )
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(book.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(colors.surfaceVariant)) {
            segments.filter { it.second > 0 }.forEach { (_, count, color) ->
                Spacer(Modifier.weight(count.toFloat()).fillMaxHeight().background(color))
            }
        }
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            segments.filter { it.first in listOf("一般", "不熟", "未选") || it.second > 0 }.forEach { (label, count, color) ->
                Text(
                    "$label $count",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (label == "未选" || label == "暂停") colors.onSurfaceVariant else color
                )
            }
            Text(
                "${book.selectedWords}/${book.totalWords}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
        val days = book.estimatedDaysToFinish(dailyNewWords)
        val estimate = when {
            book.totalWords == 0 -> "词书暂无单词"
            days == 0 -> "已覆盖全书"
            dailyNewWords <= 0 -> "当前复习量较高，暂无新词完成预估"
            days < 30 -> "预计还需 $days 天完成首轮学习"
            else -> "预计还需约 ${1 + (days - 1) / 30} 个月完成首轮学习"
        }
        Text(estimate, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordbookCatalogScreen(
    book: WordbookSummary,
    viewModel: WordbookViewModel,
    onOpenWordDetail: (String) -> Unit,
    onBack: () -> Unit
) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    val words by remember(book.id) { viewModel.observeWordChoices(book.id) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var chapter by rememberSaveable { mutableStateOf<String?>(null) }
    var showChapters by rememberSaveable { mutableStateOf(false) }

    val chapters = remember(words) { words.map { it.chapter }.distinct() }
    val groups = remember(words, query, chapter, chapters) {
        val text = query.trim()
        val visible = words.filter {
            (chapter == null || it.chapter == chapter) &&
                (text.isEmpty() || it.word.contains(text, ignoreCase = true))
        }
        if (chapters.size > 1) visible.groupBy { it.chapter } else mapOf("全书" to visible)
    }

    Scaffold(
        modifier = Modifier.testTag("wordbook_catalog"),
        topBar = {
            TopAppBar(
                title = {
                    if (searchOpen) {
                        TextField(query, { query = it }, singleLine = true, placeholder = { Text("搜索本词书") })
                    } else {
                        Text(book.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) query = ""
                    }) { Icon(Icons.Default.Search, "搜索本词书") }
                }
            )
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (chapters.size > 1) {
                item {
                    TextButton(onClick = { showChapters = true }) {
                        Text(chapter ?: "全部章节")
                    }
                }
            }
            groups.forEach { (name, entries) ->
                if (entries.isNotEmpty()) {
                    item(key = "heading:$name") {
                        Row(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(name, style = MaterialTheme.typography.bodyMedium)
                            Text("${entries.size} 词", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                items(entries, key = { "word:${it.wordId}" }) { word ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenWordDetail(word.wordId) }
                            .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(word.word, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                    HorizontalDivider(Modifier.padding(start = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            if (groups.values.all { it.isEmpty() }) {
                item {
                    Text(
                        if (query.isBlank()) "词书暂无词汇" else "未找到匹配的词汇",
                        Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    if (showChapters) {
        AlertDialog(
            onDismissRequest = { showChapters = false },
            title = { Text("章节") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        TextButton(onClick = {
                            chapter = null
                            showChapters = false
                        }) { Text("全书") }
                    }
                    items(chapters) { name ->
                        TextButton(onClick = {
                            chapter = name
                            showChapters = false
                        }) { Text(name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showChapters = false }) { Text("关闭") } }
        )
    }
}

private enum class WordSelectionFilter(val label: String) {
    UNSELECTED("未选"), SELECTED("已选"), ALL("全部"), TODAY("今日"),
    MISTAKES("顽固"), MASTERED("熟知"), PAUSED("暂停"), PENDING("待新学")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordSelectionScreen(
    book: WordbookSummary?,
    initialFilter: WordSelectionFilter,
    todaySelectionLimit: Int,
    dayRolloverHour: Int,
    activeWordbookId: String,
    viewModel: WordbookViewModel,
    onOpenWordDetail: (String) -> Unit,
    onBack: () -> Unit
) {
    val bookId = book?.id
    var filter by rememberSaveable(initialFilter) { mutableStateOf(initialFilter) }
    var drafted by rememberSaveable(bookId) { mutableStateOf(arrayListOf<String>()) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showChapters by rememberSaveable { mutableStateOf(false) }
    var chapter by rememberSaveable(bookId) { mutableStateOf<String?>(null) }
    var collapsed by rememberSaveable(bookId) { mutableStateOf(arrayListOf<String>()) }
    var showExit by remember { mutableStateOf(false) }
    val selectionSaving by viewModel.selectionSaving.collectAsStateWithLifecycle()
    val requestBack = {
        if (!selectionSaving) {
            if (drafted.isEmpty()) onBack() else showExit = true
        }
    }
    androidx.activity.compose.BackHandler(onBack = requestBack)
    val flow = remember(bookId) { viewModel.observeWordChoices(bookId) }
    val words by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val draftIds = remember(drafted) { drafted.toHashSet() }
    val status by viewModel.statusMessage.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(status) {
        status?.let {
            snackbar.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }
    val now = Instant.now()
    val todayEnd = StudyDayCalculator.endOfStudyDay(
        StudyDayCalculator.logicalDate(now, dayRolloverHour), dayRolloverHour
    ).toEpochMilli()
    val showPendingOrder = bookId == null && filter == WordSelectionFilter.PENDING
    val pendingIds = if (showPendingOrder) {
        val pendingFlow = remember(viewModel, activeWordbookId) { viewModel.observePendingWordIds(activeWordbookId) }
        pendingFlow.collectAsStateWithLifecycle(initialValue = emptyList()).value
    } else emptyList()
    val visible = remember(words, filter, todayEnd, query, chapter, bookId, pendingIds) {
        val filtered = words.filter { item ->
            (chapter == null || item.chapter == chapter) &&
                (query.isBlank() || item.word.contains(query.trim(), true) || item.definition.contains(query.trim(), true)) &&
                when (filter) {
                    WordSelectionFilter.ALL -> bookId != null || item.isSelected
                    WordSelectionFilter.SELECTED -> item.isSelected
                    WordSelectionFilter.TODAY -> item.isSelected && !item.isSuspended && !item.isMastered &&
                        (!item.isLearned || (item.dueAt ?: Long.MAX_VALUE) <= todayEnd)
                    WordSelectionFilter.MISTAKES -> item.isSelected && item.isMistake
                    WordSelectionFilter.MASTERED -> item.isMastered
                    WordSelectionFilter.PAUSED -> item.isSuspended
                    WordSelectionFilter.PENDING -> item.isSelected && !item.isLearned
                    WordSelectionFilter.UNSELECTED -> !item.isSelected
                }
        }
        if (showPendingOrder) {
            val byId = filtered.associateBy { it.wordId }
            pendingIds.mapNotNull(byId::get)
        } else filtered
    }
    val chapters = remember(words) { words.map { it.chapter }.distinct() }
    val groups = remember(visible, bookId, chapters.size) {
        if (bookId == null || chapters.size <= 1) mapOf("全书" to visible)
        else visible.groupBy { it.chapter }
    }
    val eligible = remember(visible) { visible.filterNot { it.isSelected }.map { it.wordId } }
    val selected = words.count { it.isSelected }
    val pendingDraft = drafted.size
    val tabs = if (bookId == null) listOf(
        WordSelectionFilter.SELECTED, WordSelectionFilter.TODAY, WordSelectionFilter.MISTAKES,
        WordSelectionFilter.MASTERED, WordSelectionFilter.PAUSED, WordSelectionFilter.PENDING
    ) else listOf(WordSelectionFilter.UNSELECTED, WordSelectionFilter.SELECTED, WordSelectionFilter.ALL)
    val countLabel = when (tabs.first()) {
        WordSelectionFilter.UNSELECTED -> words.size - selected
        else -> selected
    }

    if (showExit) AlertDialog(
        onDismissRequest = { showExit = false },
        title = { Text("放弃本次勾选？") },
        text = { Text("这 $pendingDraft 个词还未加入记忆计划。") },
        confirmButton = { TextButton(onClick = onBack) { Text("放弃") } },
        dismissButton = { TextButton(onClick = { showExit = false }) { Text("继续选词") } }
    )
    if (showChapters) AlertDialog(
        onDismissRequest = { showChapters = false },
        title = { Text("章节") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { TextButton(onClick = { chapter = null; showChapters = false }) { Text("全书") } }
                items(chapters) { name ->
                    TextButton(onClick = { chapter = name; collapsed = ArrayList(collapsed.filterNot { it == name }); showChapters = false }) { Text(name) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showChapters = false }) { Text("关闭") } }
    )

    Scaffold(
        modifier = Modifier.testTag(if (bookId == null) "selected_words" else "manual_word_selection"),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    if (search) TextField(query, { query = it }, singleLine = true, placeholder = { Text("搜索本词表") })
                    else Text(
                        book?.name ?: if (showPendingOrder) "待新学单词" else "已选单词",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = requestBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { search = !search; if (!search) query = "" }) {
                        Icon(Icons.Default.Search, "搜索本词表")
                    }
                }
            )
        },
        bottomBar = {
            if (bookId != null && filter != WordSelectionFilter.SELECTED) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val more = (todaySelectionLimit - pendingDraft).coerceAtLeast(0)
                        val available = eligible.filterNot { it in draftIds }
                        TextButton(enabled = !selectionSaving && more > 0 && available.isNotEmpty(), onClick = {
                            drafted = ArrayList(drafted + available.take(more))
                        }) { Text("顺选") }
                        TextButton(enabled = !selectionSaving && more > 0 && available.isNotEmpty(), onClick = {
                            drafted = ArrayList(drafted + available.shuffled().take(more))
                        }) { Text("随机") }
                        Button(
                            enabled = pendingDraft > 0 && !selectionSaving,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(6.dp),
                            onClick = {
                                viewModel.selectWords(bookId, drafted.toSet()) {
                                    drafted = arrayListOf()
                                    onBack()
                                }
                            }
                        ) { Text("今日待选 $pendingDraft/$todaySelectionLimit", textAlign = TextAlign.Center) }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (bookId != null) Row(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, tab ->
                    val value = when (index) {
                        0 -> countLabel.toString()
                        1 -> String.format(Locale.getDefault(), "%.2f%%", 100.0 * selected / words.size.coerceAtLeast(1))
                        else -> words.size.toString()
                    }
                    TextButton(modifier = Modifier.weight(1f), onClick = { filter = tab }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val color = if (tab == filter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            Text(value, color = color)
                            Text(tab.label, style = MaterialTheme.typography.labelSmall, color = color)
                        }
                    }
                }
                TextButton(onClick = { showChapters = true }) { Text("章节") }
            } else androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(tabs) { choice ->
                    FilterChip(selected = choice == filter, onClick = { filter = choice }, label = { Text(choice.label) })
                }
            }
            if (visible.isEmpty()) {
                Text("当前分类没有单词", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.runtime.key(filter, chapter) {
                LazyColumn {
                    groups.forEach { (name, chapterWords) ->
                        if (bookId != null && chapterWords.isNotEmpty()) item(key = "chapter:$name") {
                            Row(
                                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val selectable = chapterWords.filterNot { it.isSelected }.map { it.wordId }
                                val checked = selectable.isNotEmpty() && selectable.all { it in draftIds }
                                IconButton(enabled = selectable.isNotEmpty() && !selectionSaving, onClick = {
                                    drafted = if (checked) ArrayList(drafted - selectable.toSet())
                                    else ArrayList(drafted + selectable.filterNot { it in draftIds })
                                }) {
                                    Icon(
                                        if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                        if (checked) "取消勾选$name" else "勾选$name",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Row(
                                    Modifier.weight(1f).clickable {
                                        collapsed = if (name in collapsed) ArrayList(collapsed - name) else ArrayList(collapsed + name)
                                    }.padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(name, style = MaterialTheme.typography.bodyMedium)
                                    Text("${chapterWords.size}  ${if (name in collapsed) "⌄" else "⌃"}", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        if (name !in collapsed) items(chapterWords, key = { it.wordId }) { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (bookId != null) {
                                    IconButton(enabled = !item.isSelected && !selectionSaving, onClick = {
                                        drafted = if (item.wordId in draftIds) ArrayList(drafted - item.wordId)
                                        else ArrayList(drafted + item.wordId)
                                    }) {
                                        val checked = item.isSelected || item.wordId in draftIds
                                        Icon(
                                            if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                            if (checked) "取消勾选 ${item.word}" else "勾选 ${item.word}",
                                            modifier = Modifier.size(21.dp),
                                            tint = if (checked && !item.isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.weight(1f).clickable { onOpenWordDetail(item.wordId) }
                                        .padding(start = if (bookId == null) 14.dp else 2.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(item.word, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "查看 ${item.word}")
                                }
                                if (item.isSelected && !item.isLearned) {
                                    TextButton(onClick = { viewModel.deselectWord(item.wordId) }) { Text("取消选择") }
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WordbookActionTile(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.primary
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        contentColor = contentColor
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
        ) {
            Text(value, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun DailyQuotaDialog(
    initialNewGoal: Int,
    combinedGoal: Boolean,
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
                    label = { Text(if (combinedGoal) "每日总量（复习 + 新学）" else "每日新词数量") },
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
    val audioError by viewModel.audioError.collectAsStateWithLifecycle()
    audioError?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::clearAudioError,
            title = { Text("无法发音") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::clearAudioError) { Text("知道了") } }
        )
    }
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
