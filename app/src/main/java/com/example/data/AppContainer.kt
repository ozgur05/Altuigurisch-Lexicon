package com.example.data

import android.content.Context
import com.example.data.db.DictionaryDatabaseManager
import com.example.data.prefs.UserPreferencesRepository
import com.example.data.user.FavoriteEntity
import com.example.data.user.NoteEntity
import com.example.data.user.SearchHistoryEntity
import com.example.data.user.UserDatabase
import kotlinx.coroutines.flow.Flow

class UserDataRepository(private val db: UserDatabase) {
    private val dao = db.userDataDao()

    val favorites: Flow<List<FavoriteEntity>> = dao.observeFavorites()
    val notes: Flow<List<NoteEntity>> = dao.observeAllNotes()
    val searchHistory: Flow<List<SearchHistoryEntity>> = dao.observeSearchHistory()

    fun isFavorite(entryId: String): Flow<Boolean> = dao.observeIsFavorite(entryId)
    fun observeNote(entryId: String): Flow<NoteEntity?> = dao.observeNote(entryId)

    suspend fun toggleFavorite(entryId: String, displayForm: String, printedPage: Int, currentlyFavorite: Boolean) {
        if (currentlyFavorite) {
            dao.deleteFavorite(entryId)
        } else {
            dao.upsertFavorite(FavoriteEntity(entryId, displayForm, printedPage))
        }
    }

    suspend fun saveNote(entryId: String, displayForm: String, text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            dao.deleteNote(entryId)
        } else {
            dao.upsertNote(NoteEntity(entryId, displayForm, cleaned))
        }
    }

    suspend fun recordSearch(query: String, scope: String, mode: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        dao.deleteDuplicateHistory(cleaned, scope)
        dao.insertSearchHistory(SearchHistoryEntity(query = cleaned, scope = scope, mode = mode))
    }

    suspend fun clearSearchHistory() = dao.clearSearchHistory()
}

class AppContainer(context: Context) {
    val dictionaryManager: DictionaryDatabaseManager = DictionaryDatabaseManager(context.applicationContext)
    val userDatabase: UserDatabase = UserDatabase.create(context.applicationContext)
    val userDataRepository: UserDataRepository = UserDataRepository(userDatabase)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(context.applicationContext)
}
