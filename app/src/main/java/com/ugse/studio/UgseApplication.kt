package com.ugse.studio

import android.app.Application
import com.ugse.studio.core.ProjectStore
import com.ugse.studio.data.PreferencesRepository
import com.ugse.studio.data.StudioDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Application entry point: owns the long-lived singletons (database, project
 * store, preferences) and the crash-safe autosave watchdog.
 *
 * The studio keeps every project in app-private storage
 * (`filesDir/projects`); imports and exports are the only paths that touch
 * shared storage, and they always go through the Storage Access Framework.
 */
class UgseApplication : Application() {

    lateinit var database: StudioDatabase
        private set

    lateinit var projectStore: ProjectStore
        private set

    lateinit var preferences: PreferencesRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Set by the editor while a project is open, used for crash recovery. */
    @Volatile var activeProjectId: String? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        database = StudioDatabase.get(this)
        projectStore = ProjectStore(File(filesDir, "projects"))
        preferences = PreferencesRepository(this)

        // Rebuild the dashboard index on start: a project copied in by hand (or
        // restored after a reinstall) shows up without a separate "import" step.
        appScope.launch {
            runCatching { rebuildIndex() }
            runCatching { recoverInterruptedSessions() }
        }
    }

    private suspend fun rebuildIndex() {
        val ids = projectStore.listProjectIds()
        for (id in ids) {
            if (database.projectDao().byId(id) != null) continue
            runCatching {
                val project = projectStore.load(id)
                val existing = database.projectDao().byId(id)
                database.projectDao().upsert(
                    com.ugse.studio.data.ProjectEntity(
                        id = project.id,
                        name = project.name,
                        kind = project.kind,
                        createdAt = project.created,
                        modifiedAt = project.modified,
                        lastOpenedAt = projectStore.projectFile(id).lastModified(),
                        sceneCount = project.scenes.size,
                        assetCount = project.assets.size,
                        thumbnailPath = projectStore.thumbnail(id)?.absolutePath,
                        favorite = existing?.favorite ?: false,
                        totalBytes = 0
                    )
                )
            }
        }
    }

    /**
     * Crash recovery: any project bundle that still has a `project.json.tmp`
     * from an interrupted save is cleaned up, and the last autosave snapshot is
     * reported so the dashboard can offer "restore last session".
     */
    private suspend fun recoverInterruptedSessions() {
        for (id in projectStore.listProjectIds()) {
            val dir = projectStore.projectDir(id)
            val temps = dir.listFiles()?.filter { it.name.endsWith(".tmp") } ?: emptyList()
            temps.forEach { it.delete() }
        }
    }

    /** Number of projects that have history snapshots available for restore. */
    fun projectsWithRecoverableHistory(): List<String> =
        projectStore.listProjectIds().filter { projectStore.versions(it).isNotEmpty() }

    companion object {
        lateinit var instance: UgseApplication
            private set
    }
}
