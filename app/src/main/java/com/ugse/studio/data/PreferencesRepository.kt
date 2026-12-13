package com.ugse.studio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ugse-settings")

/**
 * Studio preferences (not project data). Kept intentionally small and typed; no
 * analytics, no identifiers, nothing leaves the device.
 */
data class StudioPreferences(
    val theme: String = "dark",
    val autosaveSeconds: Int = 30,
    val undoLimit: Int = 60,
    val showFps: Boolean = true,
    val gridSize2d: Float = 32f,
    val showGrid3d: Boolean = true,
    val snapEnabled: Boolean = true,
    val lastProjectId: String? = null,
    val editorQuality: String = "medium",
    val codeFontSize: Int = 14,
    val confirmDeletes: Boolean = true,
    val hardwareRenderer: String = "auto",
    val acceptedTerms: Boolean = false,
    val onboardingDone: Boolean = false
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val theme = stringPreferencesKey("theme")
        val autosave = intPreferencesKey("autosave_seconds")
        val undoLimit = intPreferencesKey("undo_limit")
        val showFps = booleanPreferencesKey("show_fps")
        val grid2d = floatPreferencesKey("grid_2d")
        val showGrid3d = booleanPreferencesKey("show_grid_3d")
        val snap = booleanPreferencesKey("snap_enabled")
        val lastProject = stringPreferencesKey("last_project")
        val quality = stringPreferencesKey("editor_quality")
        val codeFont = intPreferencesKey("code_font_size")
        val confirmDeletes = booleanPreferencesKey("confirm_deletes")
        val renderer = stringPreferencesKey("hardware_renderer")
        val terms = booleanPreferencesKey("terms_accepted")
        val onboarding = booleanPreferencesKey("onboarding_done")
    }

    val preferences: Flow<StudioPreferences> = context.dataStore.data.map { p ->
        StudioPreferences(
            theme = p[Keys.theme] ?: "dark",
            autosaveSeconds = p[Keys.autosave] ?: 30,
            undoLimit = p[Keys.undoLimit] ?: 60,
            showFps = p[Keys.showFps] ?: true,
            gridSize2d = p[Keys.grid2d] ?: 32f,
            showGrid3d = p[Keys.showGrid3d] ?: true,
            snapEnabled = p[Keys.snap] ?: true,
            lastProjectId = p[Keys.lastProject],
            editorQuality = p[Keys.quality] ?: "medium",
            codeFontSize = p[Keys.codeFont] ?: 14,
            confirmDeletes = p[Keys.confirmDeletes] ?: true,
            hardwareRenderer = p[Keys.renderer] ?: "auto",
            acceptedTerms = p[Keys.terms] ?: false,
            onboardingDone = p[Keys.onboarding] ?: false
        )
    }

    suspend fun current(): StudioPreferences = preferences.first()

    suspend fun setAutosaveSeconds(seconds: Int) =
        context.dataStore.edit { it[Keys.autosave] = seconds.coerceIn(5, 300) }

    suspend fun setUndoLimit(limit: Int) =
        context.dataStore.edit { it[Keys.undoLimit] = limit.coerceIn(10, 200) }

    suspend fun setShowFps(enabled: Boolean) =
        context.dataStore.edit { it[Keys.showFps] = enabled }

    suspend fun setGridSize(size: Float) =
        context.dataStore.edit { it[Keys.grid2d] = size.coerceIn(4f, 256f) }

    suspend fun setShowGrid3d(enabled: Boolean) =
        context.dataStore.edit { it[Keys.showGrid3d] = enabled }

    suspend fun setSnapEnabled(enabled: Boolean) =
        context.dataStore.edit { it[Keys.snap] = enabled }

    suspend fun setLastProject(id: String?) = context.dataStore.edit {
        if (id == null) it.remove(Keys.lastProject) else it[Keys.lastProject] = id
    }

    suspend fun setEditorQuality(quality: String) =
        context.dataStore.edit { it[Keys.quality] = quality }

    suspend fun setCodeFontSize(size: Int) =
        context.dataStore.edit { it[Keys.codeFont] = size.coerceIn(10, 28) }

    suspend fun setConfirmDeletes(enabled: Boolean) =
        context.dataStore.edit { it[Keys.confirmDeletes] = enabled }

    suspend fun setRenderer(renderer: String) =
        context.dataStore.edit { it[Keys.renderer] = renderer }

    suspend fun acceptTerms() = context.dataStore.edit { it[Keys.terms] = true }

    suspend fun completeOnboarding() = context.dataStore.edit {
        it[Keys.onboarding] = true
        it[Keys.terms] = true
    }

    suspend fun setOnboardingDone() = context.dataStore.edit { it[Keys.onboarding] = true }

    /** Wipes all studio preferences (Settings > Reset). */
    suspend fun reset() = context.dataStore.edit { it.clear() }
}
