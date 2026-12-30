package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppContainer
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.BrowseScreen
import com.example.ui.screens.EntryDetailScreen
import com.example.ui.screens.ReferenceAndSettingsScreen
import com.example.ui.screens.SavedScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.theme.OldUyghurDictionaryTheme
import com.example.ui.viewmodel.DictionaryViewModel
import com.example.ui.viewmodel.MainTab

class MainActivity : ComponentActivity() {
    private lateinit var container: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        container = AppContainer(applicationContext)

        setContent {
            val vm: DictionaryViewModel = viewModel(factory = DictionaryViewModel.factory(container))
            OldUyghurDictionaryApp(vm = vm)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            container.dictionaryManager.close()
        }
    }
}

@Composable
fun OldUyghurDictionaryApp(vm: DictionaryViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val dbReady by vm.dbReady.collectAsStateWithLifecycle()
    val dbError by vm.dbError.collectAsStateWithLifecycle()
    val activeTab by vm.activeTab.collectAsStateWithLifecycle()
    val searchState by vm.searchState.collectAsStateWithLifecycle()
    val browseState by vm.browseState.collectAsStateWithLifecycle()
    val referenceState by vm.referenceState.collectAsStateWithLifecycle()
    val entryStack by vm.entryStack.collectAsStateWithLifecycle()
    val currentDetail by vm.currentEntryDetail.collectAsStateWithLifecycle()
    val isLoadingEntry by vm.isLoadingEntry.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val notes by vm.notes.collectAsStateWithLifecycle()
    val searchHistory by vm.searchHistory.collectAsStateWithLifecycle()

    val strings = remember(settings.uiLanguage) { stringsFor(settings.uiLanguage) }
    val layoutDirection = if (settings.uiLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    val favoriteIds = remember(favorites) { favorites.map { it.entryId }.toSet() }
    val notesByEntryId = remember(notes) { notes.associate { it.entryId to it.noteText } }

    OldUyghurDictionaryTheme(
        themePreference = settings.themePreference,
        uiLanguage = settings.uiLanguage,
        textScale = settings.textScale
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
            if (!dbReady) {
                Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { pad ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(pad)
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            if (dbError != null) {
                                Text(
                                    text = strings.databaseError,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = dbError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            } else {
                                CircularProgressIndicator(modifier = Modifier.size(40.dp))
                                Text(
                                    text = strings.preparingDatabase,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                return@CompositionLocalProvider
            }

            // Entry Detail screen (preserves back stack & reader scroll position)
            val topFrame = entryStack.lastOrNull()
            if (topFrame != null) {
                EntryDetailScreen(
                    detail = currentDetail,
                    isLoading = isLoadingEntry,
                    initialScrollIndex = topFrame.scrollIndex,
                    matchedSenseOrder = topFrame.matchedSenseOrder,
                    strings = strings,
                    turkishFirst = settings.turkishFirst,
                    isFavorite = currentDetail?.entryId?.let { it in favoriteIds } == true,
                    existingNoteText = currentDetail?.entryId?.let { notesByEntryId[it] }.orEmpty(),
                    abbreviations = referenceState.abbreviations,
                    symbols = referenceState.symbols,
                    onBack = { vm.navigateBackFromEntry() },
                    onSaveScrollIndex = { vm.saveTopScrollIndex(it) },
                    onOpenEntry = { targetId -> vm.openEntry(targetId) },
                    onToggleFavorite = { d, fav -> vm.toggleFavorite(d, fav) },
                    onSaveNote = { d, txt -> vm.saveNote(d, txt) }
                )
                return@CompositionLocalProvider
            }

            // Adaptive shell: NavigationRail on expanded screens (>= 680dp), NavigationBar on phones
            val navItems = listOf(
                Triple(MainTab.SEARCH, strings.navSearch, Icons.Filled.Search to Icons.Outlined.Search),
                Triple(MainTab.BROWSE, strings.navBrowse, Icons.Filled.MenuBook to Icons.Outlined.MenuBook),
                Triple(MainTab.SAVED, strings.navSaved, Icons.Filled.Bookmark to Icons.Outlined.BookmarkBorder),
                Triple(MainTab.REFERENCE, strings.navReference, Icons.Filled.Tune to Icons.Outlined.Tune)
            )

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 680.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    bottomBar = {
                        if (!useRail) {
                            NavigationBar {
                                navItems.forEach { (tab, label, icons) ->
                                    val selected = (activeTab == tab)
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { vm.selectTab(tab) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) icons.first else icons.second,
                                                contentDescription = label
                                            )
                                        },
                                        label = { Text(label, maxLines = 1) },
                                        modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail {
                                navItems.forEach { (tab, label, icons) ->
                                    val selected = (activeTab == tab)
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { vm.selectTab(tab) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) icons.first else icons.second,
                                                contentDescription = label
                                            )
                                        },
                                        label = { Text(label, maxLines = 1) },
                                        modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            when (activeTab) {
                                MainTab.SEARCH -> SearchScreen(
                                    state = searchState,
                                    strings = strings,
                                    turkishFirst = settings.turkishFirst,
                                    history = searchHistory,
                                    onQueryChange = vm::onQueryChange,
                                    onScopeChange = vm::onScopeChange,
                                    onModeChange = vm::onSearchModeChange,
                                    onSubmitSearch = vm::submitSearchNow,
                                    onLoadMore = vm::loadMoreSearchResults,
                                    onEntryClick = { entry ->
                                        vm.openEntry(
                                            entryId = entry.entryId,
                                            highlightQuery = searchState.query,
                                            matchedSenseOrder = entry.matchedSenseOrder,
                                            recordCurrentSearch = true
                                        )
                                    },
                                    onHistoryClick = vm::applyHistorySearch,
                                    onClearHistory = vm::clearSearchHistory
                                )

                                MainTab.BROWSE -> BrowseScreen(
                                    state = browseState,
                                    strings = strings,
                                    turkishFirst = settings.turkishFirst,
                                    onSelectSection = vm::loadBrowseSection,
                                    onJumpToPage = vm::jumpToPrintedPage,
                                    onLoadMore = vm::loadMoreBrowseSection,
                                    onEntryClick = { entry -> vm.openEntry(entry.entryId) }
                                )

                                MainTab.SAVED -> SavedScreen(
                                    favorites = favorites,
                                    notes = notes,
                                    strings = strings,
                                    onOpenEntry = { id -> vm.openEntry(id) }
                                )

                                MainTab.REFERENCE -> ReferenceAndSettingsScreen(
                                    referenceState = referenceState,
                                    settings = settings,
                                    strings = strings,
                                    onSetLanguage = vm::setUiLanguage,
                                    onSetTurkishFirst = vm::setTurkishFirst,
                                    onSetDefaultMode = vm::setDefaultSearchMode,
                                    onSetTextScale = vm::setTextScale,
                                    onSetTheme = vm::setThemePreference,
                                    onClearHistory = vm::clearSearchHistory
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
