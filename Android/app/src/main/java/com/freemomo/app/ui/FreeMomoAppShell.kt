package com.freemomo.app.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.freemomo.app.viewmodel.ProfileAndDataViewModel
import com.freemomo.domain.model.ExportScope
import com.freemomo.domain.model.AppThemeMode
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.learning.LearningViewModel
import com.freemomo.learning.ui.StudyTabRootScreen
import com.freemomo.review.ReviewQueueScreen
import com.freemomo.review.ReviewQueueViewModel
import com.freemomo.statistics.StatisticsScreen
import com.freemomo.statistics.StatisticsViewModel
import com.freemomo.ui.theme.FreeMomoTheme
import com.freemomo.wordbook.WordbookViewModel
import com.freemomo.wordbook.ui.WordCollectionScreen
import com.freemomo.wordbook.ui.WordDetailScreen
import com.freemomo.wordbook.ui.WordbookHubScreen

object FreeMomoRoutes {
    const val TAB_STUDY = "tab_study"
    const val TAB_WORDBOOKS = "tab_wordbooks"
    const val TAB_STATISTICS = "tab_statistics"
    const val TAB_PROFILE = "tab_profile"

    const val REVIEW_QUEUE = "review_queue"
    const val WORD_DETAIL = "word_detail/{wordId}"
    const val FAVORITES = "favorites"
    const val MISTAKE_BOOK = "mistake_book"
    const val MASTERED_WORDS = "mastered_words"
    const val MEMORY_SETTINGS = "memory_settings"
    const val AUDIO_SETTINGS = "audio_settings"
    const val DATA_MANAGEMENT = "data_management"

    fun wordDetail(wordId: String) = "word_detail/$wordId"
}

@Composable
private fun freeMomoNavigationItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = MaterialTheme.colorScheme.primary,
    selectedTextColor = MaterialTheme.colorScheme.primary,
    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    indicatorColor = androidx.compose.ui.graphics.Color.Transparent
)

@Composable
fun FreeMomoAppShell() {
    val learningViewModel: LearningViewModel = hiltViewModel()
    val wordbookViewModel: WordbookViewModel = hiltViewModel()
    val profileViewModel: ProfileAndDataViewModel = hiltViewModel()

    val settings by profileViewModel.settings.collectAsStateWithLifecycle()
    val dashboard by learningViewModel.dashboardState.collectAsStateWithLifecycle()
    val session by learningViewModel.sessionState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val view = LocalView.current
    val darkTheme = when (settings.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val statusBarColor = when {
        darkTheme -> Color(0xFF202123)
        currentRoute == FreeMomoRoutes.TAB_STUDY && session.isInSession -> Color(0xFF5099A7)
        else -> if (darkTheme) Color(0xFF202123) else Color(0xFFF6F7F8)
    }

    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val topLevelRoutes = setOf(
        FreeMomoRoutes.TAB_STUDY,
        FreeMomoRoutes.TAB_WORDBOOKS,
        FreeMomoRoutes.TAB_STATISTICS,
        FreeMomoRoutes.TAB_PROFILE
    )
    val showBottomBar = currentRoute in topLevelRoutes

    FreeMomoTheme(themeMode = settings.themeMode) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(statusBarColor)
        ) {
            Scaffold(
            bottomBar = {
                if (showBottomBar) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().navigationBarsPadding().height(56.dp)) {
                        NavigationBarItem(
                            selected = currentRoute == FreeMomoRoutes.TAB_STUDY,
                            onClick = {
                                navController.navigate(FreeMomoRoutes.TAB_STUDY) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.Default.AccessTime, contentDescription = "复习") },
                            label = { Text("复习", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("nav_tab_study"),
                            colors = freeMomoNavigationItemColors()
                        )

                        val unlearnedBadge = dashboard?.newWordsToSelect ?: 0
                        NavigationBarItem(
                            selected = currentRoute == FreeMomoRoutes.TAB_WORDBOOKS,
                            onClick = {
                                navController.navigate(FreeMomoRoutes.TAB_WORDBOOKS) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (unlearnedBadge > 0) {
                                            Badge(
                                                containerColor = Color(0xFFD9544D),
                                                contentColor = Color.White
                                            ) {
                                                Text("$unlearnedBadge")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "选词")
                                }
                            },
                            label = { Text("选词", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("nav_tab_wordbooks"),
                            colors = freeMomoNavigationItemColors()
                        )

                        NavigationBarItem(
                            selected = currentRoute == FreeMomoRoutes.TAB_STATISTICS,
                            onClick = {
                                navController.navigate(FreeMomoRoutes.TAB_STATISTICS) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = "统计") },
                            label = { Text("统计", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("nav_tab_statistics"),
                            colors = freeMomoNavigationItemColors()
                        )

                        NavigationBarItem(
                            selected = currentRoute == FreeMomoRoutes.TAB_PROFILE,
                            onClick = {
                                navController.navigate(FreeMomoRoutes.TAB_PROFILE) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(Icons.Default.PersonOutline, contentDescription = "我的") },
                            label = { Text("我的", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("nav_tab_profile"),
                            colors = freeMomoNavigationItemColors()
                        )
                            }
                        }
                    }
                }
            }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = FreeMomoRoutes.TAB_STUDY,
                    modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
                ) {
                composable(FreeMomoRoutes.TAB_STUDY) {
                    StudyTabRootScreen(
                        viewModel = learningViewModel,
                        onOpenWordDetail = { wid -> navController.navigate(FreeMomoRoutes.wordDetail(wid)) },
                        onNavigateToWordbooks = {
                            navController.navigate(FreeMomoRoutes.TAB_WORDBOOKS) {
                                launchSingleTop = true
                            }
                        },
                        onNavigateToReviewQueue = { navController.navigate(FreeMomoRoutes.REVIEW_QUEUE) }
                    )
                }

                composable(FreeMomoRoutes.TAB_WORDBOOKS) {
                    WordbookHubScreen(
                        viewModel = wordbookViewModel,
                        dueReviewsCount = dashboard?.dueReviewsCount ?: 0,
                        remainingNewCount = dashboard?.remainingNewWordsToday ?: 0,
                        onOpenWordDetail = { wid -> navController.navigate(FreeMomoRoutes.wordDetail(wid)) },
                        newWordSlots = dashboard?.newWordsToSelect ?: 0,
                        averageNewWords = dashboard?.avgDailyNewWords ?: 0.0,
                        onStartReview = { navController.navigate(FreeMomoRoutes.REVIEW_QUEUE) },
                        onStartNew = {
                            navController.navigate(FreeMomoRoutes.TAB_STUDY) {
                                popUpTo(navController.graph.findStartDestination().id)
                                launchSingleTop = true
                            }
                            learningViewModel.startSession(includeNewWords = true, includeDueReviews = false)
                        },
                        onRelearnBook = { bookId, random ->
                            navController.navigate(FreeMomoRoutes.TAB_STUDY) {
                                popUpTo(navController.graph.findStartDestination().id)
                                launchSingleTop = true
                            }
                            learningViewModel.relearnWordbook(bookId, random)
                        }
                    )
                }

                composable(FreeMomoRoutes.TAB_STATISTICS) {
                    val statVm: StatisticsViewModel = hiltViewModel()
                    StatisticsScreen(viewModel = statVm)
                }

                composable(FreeMomoRoutes.TAB_PROFILE) {
                    ProfileAndSettingsScreen(
                        viewModel = profileViewModel,
                        onOpenDataManagement = { navController.navigate(FreeMomoRoutes.DATA_MANAGEMENT) },
                        onOpenFavorites = { navController.navigate(FreeMomoRoutes.FAVORITES) },
                        onOpenMistakeBook = { navController.navigate(FreeMomoRoutes.MISTAKE_BOOK) },
                        onOpenMemorySettings = { navController.navigate(FreeMomoRoutes.MEMORY_SETTINGS) },
                        onOpenPronunciationSettings = { navController.navigate(FreeMomoRoutes.AUDIO_SETTINGS) }
                    )
                }

                composable(FreeMomoRoutes.REVIEW_QUEUE) {
                    val reviewVm: ReviewQueueViewModel = hiltViewModel()
                    ReviewQueueScreen(
                        viewModel = reviewVm,
                        onBack = { navController.popBackStack() },
                        onStartPureReviewSession = {
                            navController.popBackStack()
                            learningViewModel.startSession(includeNewWords = false, includeDueReviews = true)
                        },
                        onOpenWordDetail = { wid -> navController.navigate(FreeMomoRoutes.wordDetail(wid)) }
                    )
                }

                composable(
                    route = FreeMomoRoutes.WORD_DETAIL,
                    arguments = listOf(navArgument("wordId") { type = NavType.StringType })
                ) { backStackEntry ->
                    val wordId = backStackEntry.arguments?.getString("wordId").orEmpty()
                    WordDetailScreen(
                        wordId = wordId,
                        viewModel = wordbookViewModel,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(FreeMomoRoutes.FAVORITES) {
                    val items by wordbookViewModel.favorites.collectAsStateWithLifecycle()
                    WordCollectionScreen(
                        title = "我的收藏夹",
                        items = items,
                        isMistakeBook = false,
                        onBack = { navController.popBackStack() },
                        onOpenWordDetail = { wid -> navController.navigate(FreeMomoRoutes.wordDetail(wid)) },
                        onSpeak = { txt -> wordbookViewModel.speak(txt) },
                        onRemoveItem = { wid -> wordbookViewModel.toggleFavorite(wid) },
                        onExportCollection = {
                            wordbookViewModel.exportWordbookToAppFile(ExportScope.FAVORITES, WordbookImportFormat.JSON)
                        }
                    )
                }

                composable(FreeMomoRoutes.MISTAKE_BOOK) {
                    val items by wordbookViewModel.mistakes.collectAsStateWithLifecycle()
                    WordCollectionScreen(
                        title = "顽固生词本",
                        items = items,
                        isMistakeBook = true,
                        onBack = { navController.popBackStack() },
                        onOpenWordDetail = { wid -> navController.navigate(FreeMomoRoutes.wordDetail(wid)) },
                        onSpeak = { txt -> wordbookViewModel.speak(txt) },
                        onRemoveItem = { wid -> wordbookViewModel.resolveMistakeWord(wid) },
                        onStartMistakeDrill = {
                            navController.navigate(FreeMomoRoutes.TAB_STUDY) {
                                popUpTo(navController.graph.findStartDestination().id)
                                launchSingleTop = true
                            }
                            learningViewModel.startSession(mistakeBookOnly = true)
                        },
                        onExportCollection = {
                            wordbookViewModel.exportWordbookToAppFile(ExportScope.MISTAKE_BOOK, WordbookImportFormat.CSV)
                        }
                    )
                }

                composable(FreeMomoRoutes.MASTERED_WORDS) {
                    val items by wordbookViewModel.mastered.collectAsStateWithLifecycle()
                    WordCollectionScreen(
                        title = "已熟知单词",
                        items = items,
                        isMistakeBook = false,
                        onBack = { navController.popBackStack() },
                        onOpenWordDetail = { wid -> navController.navigate(FreeMomoRoutes.wordDetail(wid)) },
                        onSpeak = { txt -> wordbookViewModel.speak(txt) },
                        onRemoveItem = { wid -> wordbookViewModel.toggleMastered(wid, false) },
                        onExportCollection = {
                            wordbookViewModel.exportWordbookToAppFile(ExportScope.MASTERED_WORDS, WordbookImportFormat.JSON)
                        }
                    )
                }

                composable(FreeMomoRoutes.MEMORY_SETTINGS) {
                    MemorySettingsScreen(profileViewModel) { navController.popBackStack() }
                }

                composable(FreeMomoRoutes.AUDIO_SETTINGS) {
                    PronunciationSettingsScreen(profileViewModel) { navController.popBackStack() }
                }

                composable(FreeMomoRoutes.DATA_MANAGEMENT) {
                    DataManagementScreen(
                        viewModel = profileViewModel,
                        onBack = { navController.popBackStack() },
                        onDataRestored = learningViewModel::exitSession
                    )
                }
                }
            }
            Spacer(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(statusBarColor)
            )
        }
    }
}
