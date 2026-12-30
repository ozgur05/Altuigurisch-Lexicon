package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AppContainer
import com.example.data.UserDataRepository
import com.example.data.db.DictionaryDatabaseManager
import com.example.data.model.AbbreviationRecord
import com.example.data.model.DictionaryEntryDetail
import com.example.data.model.DictionaryEntrySummary
import com.example.data.model.SearchMode
import com.example.data.model.SearchScope
import com.example.data.model.SectionIndexItem
import com.example.data.model.SourceMetadataInfo
import com.example.data.model.SymbolRecord
import com.example.data.model.ThemePreference
import com.example.data.model.UiLanguage
import com.example.data.prefs.UserPreferencesRepository
import com.example.data.prefs.UserSettings
import com.example.data.user.FavoriteEntity
import com.example.data.user.NoteEntity
import com.example.data.user.SearchHistoryEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MainTab { SEARCH, BROWSE, SAVED, REFERENCE }

data class EntryStackFrame(
    val entryId: String,
    val highlightQuery: String? = null,
    val matchedSenseOrder: Int? = null,
    val scrollIndex: Int = 0
)

data class SearchUiState(
    val query: String = "",
    val scope: SearchScope = SearchScope.ALL,
    val mode: SearchMode = SearchMode.RELAXED,
    val results: List<DictionaryEntrySummary> = emptyList(),
    val isSearching: Boolean = false,
    val hasMore: Boolean = false,
    val elapsedMs: Long = 0L,
    val pageOffset: Int = 0
)

data class BrowseUiState(
    val sections: List<SectionIndexItem> = emptyList(),
    val selectedSection: String = "a",
    val selectedPrintedPage: Int? = null,
    val selectedPdfPage: Int? = null,
    val entries: List<DictionaryEntrySummary> = emptyList(),
    val isLoading: Boolean = false,
    val hasMore: Boolean = false,
    val pageError: Boolean = false
)

data class ReferenceUiState(
    val abbreviations: List<AbbreviationRecord> = emptyList(),
    val symbols: List<SymbolRecord> = emptyList(),
    val metadata: SourceMetadataInfo? = null
)

class DictionaryViewModel(
    private val dictManager: DictionaryDatabaseManager,
    private val userRepo: UserDataRepository,
    private val prefsRepo: UserPreferencesRepository
) : ViewModel() {

    private val _dbReady = MutableStateFlow(false)
    val dbReady: StateFlow<Boolean> = _dbReady.asStateFlow()

    private val _dbError = MutableStateFlow<String?>(null)
    val dbError: StateFlow<String?> = _dbError.asStateFlow()

    private val _activeTab = MutableStateFlow(MainTab.SEARCH)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _browseState = MutableStateFlow(BrowseUiState())
    val browseState: StateFlow<BrowseUiState> = _browseState.asStateFlow()

    private val _referenceState = MutableStateFlow(ReferenceUiState())
    val referenceState: StateFlow<ReferenceUiState> = _referenceState.asStateFlow()

    // Navigation back stack for Entry Detail (preserves scroll position & prevents loops)
    private val _entryStack = MutableStateFlow<List<EntryStackFrame>>(emptyList())
    val entryStack: StateFlow<List<EntryStackFrame>> = _entryStack.asStateFlow()

    private val _currentEntryDetail = MutableStateFlow<DictionaryEntryDetail?>(null)
    val currentEntryDetail: StateFlow<DictionaryEntryDetail?> = _currentEntryDetail.asStateFlow()

    private val _isLoadingEntry = MutableStateFlow(false)
    val isLoadingEntry: StateFlow<Boolean> = _isLoadingEntry.asStateFlow()

    val settings: StateFlow<UserSettings> = prefsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val favorites: StateFlow<List<FavoriteEntity>> = userRepo.favorites
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteEntity>> = userRepo.notes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchHistory: StateFlow<List<SearchHistoryEntity>> = userRepo.searchHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var searchJob: Job? = null
    private var entryLoadJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                dictManager.ensureReady()
                val sections = dictManager.getSectionIndex()
                val abbrevs = dictManager.getAbbreviations()
                val symbols = dictManager.getSymbols()
                val meta = dictManager.getSourceMetadata()
                _referenceState.value = ReferenceUiState(abbrevs, symbols, meta)
                _browseState.update { it.copy(sections = sections) }
                _dbReady.value = true
                // Pre-load section 'a' for Browse tab
                loadBrowseSection("a")
            } catch (e: Exception) {
                _dbError.value = e.message ?: "Unknown database error"
            }
        }
        // Sync default search mode preference on startup
        viewModelScope.launch {
            prefsRepo.settingsFlow.collect { s ->
                if (_searchState.value.query.isEmpty()) {
                    _searchState.update { it.copy(mode = s.defaultSearchMode) }
                }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _activeTab.value = tab
    }

    fun onQueryChange(newQuery: String) {
        _searchState.update { it.copy(query = newQuery) }
        triggerDebouncedSearch(debounceMs = 110L)
    }

    fun onScopeChange(scope: SearchScope) {
        _searchState.update { it.copy(scope = scope) }
        triggerDebouncedSearch(debounceMs = 0L)
    }

    fun onSearchModeChange(mode: SearchMode) {
        _searchState.update { it.copy(mode = mode) }
        triggerDebouncedSearch(debounceMs = 0L)
    }

    fun submitSearchNow() {
        val state = _searchState.value
        if (state.query.isNotBlank()) {
            viewModelScope.launch {
                userRepo.recordSearch(state.query, state.scope.key, state.mode.key)
            }
        }
        triggerDebouncedSearch(debounceMs = 0L)
    }

    fun applyHistorySearch(item: SearchHistoryEntity) {
        val scope = SearchScope.entries.firstOrNull { it.key == item.scope } ?: SearchScope.ALL
        val mode = SearchMode.entries.firstOrNull { it.key == item.mode } ?: SearchMode.RELAXED
        _searchState.update { it.copy(query = item.query, scope = scope, mode = mode) }
        triggerDebouncedSearch(debounceMs = 0L)
    }

    fun clearSearchHistory() {
        viewModelScope.launch { userRepo.clearSearchHistory() }
    }

    private fun triggerDebouncedSearch(debounceMs: Long) {
        searchJob?.cancel()
        val snap = _searchState.value
        if (snap.query.isBlank()) {
            _searchState.update { it.copy(results = emptyList(), isSearching = false, hasMore = false, elapsedMs = 0L, pageOffset = 0) }
            return
        }
        searchJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            _searchState.update { it.copy(isSearching = true) }
            val start = System.nanoTime()
            val pageSize = 30
            val hits = dictManager.search(snap.query, snap.scope, snap.mode, limit = pageSize + 1, offset = 0)
            val elapsed = (System.nanoTime() - start) / 1_000_000L
            val hasMore = hits.size > pageSize
            _searchState.update {
                it.copy(
                    results = hits.take(pageSize),
                    isSearching = false,
                    hasMore = hasMore,
                    elapsedMs = elapsed,
                    pageOffset = pageSize
                )
            }
        }
    }

    fun loadMoreSearchResults() {
        val snap = _searchState.value
        if (snap.isSearching || !snap.hasMore || snap.query.isBlank()) return
        viewModelScope.launch {
            _searchState.update { it.copy(isSearching = true) }
            val pageSize = 30
            val next = dictManager.search(snap.query, snap.scope, snap.mode, limit = pageSize + 1, offset = snap.pageOffset)
            val hasMore = next.size > pageSize
            _searchState.update {
                it.copy(
                    results = (it.results + next.take(pageSize)).distinctBy { e -> e.entryId },
                    isSearching = false,
                    hasMore = hasMore,
                    pageOffset = it.pageOffset + pageSize
                )
            }
        }
    }

    fun openEntry(
        entryId: String,
        highlightQuery: String? = null,
        matchedSenseOrder: Int? = null,
        recordCurrentSearch: Boolean = false
    ) {
        if (recordCurrentSearch) {
            val st = _searchState.value
            if (st.query.isNotBlank()) {
                viewModelScope.launch {
                    userRepo.recordSearch(st.query, st.scope.key, st.mode.key)
                }
            }
        }
        val currentStack = _entryStack.value
        // Prevent navigation loop if target is already top of stack
        if (currentStack.lastOrNull()?.entryId == entryId) return
        // If target already exists deeper in stack (cyclic reference jump), unwind to it cleanly
        val existingIdx = currentStack.indexOfLast { it.entryId == entryId }
        val nextStack = if (existingIdx >= 0) {
            currentStack.subList(0, existingIdx + 1)
        } else {
            currentStack + EntryStackFrame(entryId, highlightQuery, matchedSenseOrder)
        }
        _entryStack.value = nextStack
        loadTopEntry(entryId)
    }

    fun saveTopScrollIndex(scrollIndex: Int) {
        val stack = _entryStack.value
        if (stack.isEmpty()) return
        val updated = stack.toMutableList()
        updated[updated.lastIndex] = updated.last().copy(scrollIndex = scrollIndex)
        _entryStack.value = updated
    }

    fun navigateBackFromEntry(): Boolean {
        val stack = _entryStack.value
        if (stack.isEmpty()) return false
        val popped = stack.dropLast(1)
        _entryStack.value = popped
        if (popped.isEmpty()) {
            _currentEntryDetail.value = null
        } else {
            loadTopEntry(popped.last().entryId)
        }
        return true
    }

    private fun loadTopEntry(entryId: String) {
        entryLoadJob?.cancel()
        entryLoadJob = viewModelScope.launch {
            _isLoadingEntry.value = true
            _currentEntryDetail.value = dictManager.getEntryDetail(entryId)
            _isLoadingEntry.value = false
        }
    }

    fun loadBrowseSection(section: String) {
        viewModelScope.launch {
            _browseState.update {
                it.copy(
                    selectedSection = section,
                    selectedPrintedPage = null,
                    selectedPdfPage = null,
                    isLoading = true,
                    pageError = false
                )
            }
            val pageSize = 50
            val rows = dictManager.browseBySection(section, limit = pageSize + 1, offset = 0)
            _browseState.update {
                it.copy(
                    entries = rows.take(pageSize),
                    isLoading = false,
                    hasMore = rows.size > pageSize
                )
            }
        }
    }

    fun loadMoreBrowseSection() {
        val st = _browseState.value
        if (st.isLoading || !st.hasMore || st.selectedPrintedPage != null) return
        viewModelScope.launch {
            _browseState.update { it.copy(isLoading = true) }
            val pageSize = 50
            val next = dictManager.browseBySection(st.selectedSection, limit = pageSize + 1, offset = st.entries.size)
            _browseState.update {
                it.copy(
                    entries = (it.entries + next.take(pageSize)).distinctBy { e -> e.entryId },
                    isLoading = false,
                    hasMore = next.size > pageSize
                )
            }
        }
    }

    fun jumpToPrintedPage(pageNumber: Int) {
        if (pageNumber !in 1..929) {
            _browseState.update { it.copy(pageError = true) }
            return
        }
        viewModelScope.launch {
            _browseState.update { it.copy(isLoading = true, pageError = false) }
            val pdfPage = dictManager.getPdfPageForPrintedPage(pageNumber)
            val rows = dictManager.browseByPrintedPage(pageNumber)
            _browseState.update {
                it.copy(
                    selectedPrintedPage = pageNumber,
                    selectedPdfPage = pdfPage,
                    entries = rows,
                    isLoading = false,
                    hasMore = false
                )
            }
        }
    }

    fun toggleFavorite(detail: DictionaryEntryDetail, currentlyFavorite: Boolean) {
        viewModelScope.launch {
            userRepo.toggleFavorite(detail.entryId, detail.displayForm, detail.printedPageStart, currentlyFavorite)
        }
    }

    fun saveNote(detail: DictionaryEntryDetail, text: String) {
        viewModelScope.launch {
            userRepo.saveNote(detail.entryId, detail.displayForm, text)
        }
    }

    fun setUiLanguage(language: UiLanguage) {
        viewModelScope.launch { prefsRepo.setUiLanguage(language) }
    }

    fun setTurkishFirst(turkishFirst: Boolean) {
        viewModelScope.launch { prefsRepo.setTurkishFirst(turkishFirst) }
    }

    fun setDefaultSearchMode(mode: SearchMode) {
        viewModelScope.launch {
            prefsRepo.setSearchMode(mode)
            _searchState.update { it.copy(mode = mode) }
        }
    }

    fun setTextScale(scale: Float) {
        viewModelScope.launch { prefsRepo.setTextScale(scale) }
    }

    fun setThemePreference(pref: ThemePreference) {
        viewModelScope.launch { prefsRepo.setThemePreference(pref) }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DictionaryViewModel(
                        container.dictionaryManager,
                        container.userDataRepository,
                        container.preferencesRepository
                    ) as T
                }
            }
    }
}
