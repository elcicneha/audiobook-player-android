package com.neha.music.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class UserPrefsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val flow: Flow<UserPrefs> = dataStore.data.map { prefs ->
        UserPrefs(
            skipBackSeconds = prefs[UserPrefsKeys.SKIP_BACK_SECONDS] ?: 10,
            skipForwardSeconds = prefs[UserPrefsKeys.SKIP_FORWARD_SECONDS] ?: 30,
            lastBookId = prefs[UserPrefsKeys.LAST_BOOK_ID],
            rootTreeUri = prefs[UserPrefsKeys.ROOT_TREE_URI],
            libraryViewMode = prefs[UserPrefsKeys.LIBRARY_VIEW_MODE]
                ?.let { runCatching { LibraryViewMode.valueOf(it) }.getOrNull() }
                ?: LibraryViewMode.GRID
        )
    }

    suspend fun setSkipBackSeconds(seconds: Int) {
        require(seconds in setOf(10, 30, 60)) { "skip back must be 10/30/60" }
        dataStore.edit { it[UserPrefsKeys.SKIP_BACK_SECONDS] = seconds }
    }

    suspend fun setSkipForwardSeconds(seconds: Int) {
        require(seconds in setOf(10, 30, 60)) { "skip forward must be 10/30/60" }
        dataStore.edit { it[UserPrefsKeys.SKIP_FORWARD_SECONDS] = seconds }
    }

    suspend fun setLastBookId(id: Long?) {
        dataStore.edit { prefs ->
            if (id == null) prefs.remove(UserPrefsKeys.LAST_BOOK_ID)
            else prefs[UserPrefsKeys.LAST_BOOK_ID] = id
        }
    }

    suspend fun setLibraryViewMode(mode: LibraryViewMode) {
        dataStore.edit { it[UserPrefsKeys.LIBRARY_VIEW_MODE] = mode.name }
    }

    suspend fun setRootTreeUri(uri: String?) {
        dataStore.edit { prefs ->
            if (uri == null) prefs.remove(UserPrefsKeys.ROOT_TREE_URI)
            else prefs[UserPrefsKeys.ROOT_TREE_URI] = uri
        }
    }
}
