package com.nehagupta.audiobook.prefs

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

internal object UserPrefsKeys {
    val SKIP_BACK_SECONDS = intPreferencesKey("skip_back_seconds")
    val SKIP_FORWARD_SECONDS = intPreferencesKey("skip_forward_seconds")
    val LAST_BOOK_ID = longPreferencesKey("last_book_id")
    val LIBRARY_VIEW_MODE = stringPreferencesKey("library_view_mode")
    val ROOT_TREE_URI = stringPreferencesKey("root_tree_uri")
    val FOLDER_PATH_STACK = stringPreferencesKey("folder_path_stack")
    val SMART_REWIND_ENABLED = booleanPreferencesKey("smart_rewind_enabled")
}
