package com.ugse.studio.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ugse.studio.core.ProjectStore
import com.ugse.studio.data.BuildRecordEntity
import com.ugse.studio.data.PreferencesRepository
import com.ugse.studio.data.ProjectEntity
import com.ugse.studio.data.StudioDatabase
import com.ugse.studio.model.AnimationClip
import com.ugse.studio.model.AnimationTrack
import com.ugse.studio.model.AssetRef
import com.ugse.studio.model.Component
import com.ugse.studio.model.ComponentCodec
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.GraphEdge
import com.ugse.studio.model.GraphNode
import com.ugse.studio.model.Keyframe
import com.ugse.studio.model.Material
import com.ugse.studio.model.Project
import com.ugse.studio.model.ProjectKind
import com.ugse.studio.model.Scene
import com.ugse.studio.model.ScriptFile
import com.ugse.studio.model.ScriptLanguage
import com.ugse.studio.model.TileLayer
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import com.ugse.studio.model.VisualGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Single source of truth for the editor session.
 *
 * Immutable [Project] snapshots + an undo/redo stack of snapshots: every edit
 * goes through [mutate], which pushes the previous snapshot and applies the
 * change. Coalescing groups rapid edits (dragging a slider) into one undo step.
 */
class EditorViewModel(
    private val store: ProjectStore,
    private val database: StudioDatabase,
    private val prefs: PreferencesRepository
) : ViewModel() {

    data class UiState(
        val project: Project? = null,
        val activeSceneId: String? = null,
        val selectedObjectId: String? = null,
        val selectedAssetId: String? = null,
        val selectedGraphId: String? = null,
        val selectedScriptId: String? = null,
        val playing: Boolean = false,
        val paused: Boolean = false,
        val dirty: Boolean = false,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val status: String? = null,
        val error: String? = null,
        val isLoading: Boolean = false,
        val undoDepth: Int = 0,
        val redoDepth: Int = 0,
        val lastSavedAt: Long = 0L,
        val selectionRevision: Int = 0
    ) {
        val activeScene: Scene? get() = project?.scene(activeSceneId ?: project.startSceneId ?: "")
        val selectedObject: GameObject? get() = activeScene?.objectById(selectedObjectId)
    }

    private val _state = MutableStateFlow(UiState())

    companion object {
        fun factory(
            store: ProjectStore,
            database: StudioDatabase,
            prefs: PreferencesRepository
        ): androidx.lifecycle.ViewModelProvider.Factory =
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    EditorViewModel(store, database, prefs) as T
            }
    }
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()
    private var coalescingKey: String? = null
    private var coalesceStart: Project? = null
    private var undoLimit = 60

    val activeProjectId: String? get() = _state.value.project?.id

    init {
        viewModelScope.launch {
            undoLimit = prefs.current().undoLimit
        }
    }

    // ------------------------------------------------------------------ load

    fun openProject(projectId: String) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val result = runCatching { withContext(Dispatchers.IO) { store.load(projectId) } }
            result.onSuccess { project ->
                undoStack.clear(); redoStack.clear()
                _state.update {
                    it.copy(
                        project = project,
                        activeSceneId = project.startScene?.id,
                        selectedObjectId = null,
                        playing = false,
                        paused = false,
                        dirty = false,
                        isLoading = false,
                        canUndo = false,
                        canRedo = false,
                        undoDepth = 0,
                        redoDepth = 0
                    )
                }
                withContext(Dispatchers.IO) {
                    indexProject(project, touchOpened = true)
                    prefs.setLastProject(project.id)
                }
                _messages.emit("Opened '${project.name}'")
            }.onFailure { e ->
                _state.update { it.copy(isLoading = false, error = e.message ?: "Could not open project") }
                _messages.emit("Failed to open project: ${e.message}")
            }
        }
    }

    fun closeProject() {
        val project = _state.value.project ?: return
        if (_state.value.dirty) {
            viewModelScope.launch { save(silent = true) }
        }
        _state.update { UiState() }
    }

    fun setProject(project: Project, markDirty: Boolean = true) {
        undoStack.clear(); redoStack.clear()
        _state.update {
            it.copy(
                project = project,
                activeSceneId = project.startScene?.id,
                selectedObjectId = null,
                dirty = markDirty,
                canUndo = false,
                canRedo = false,
                undoDepth = 0,
                redoDepth = 0
            )
        }
    }

    // ------------------------------------------------------------------ save

    fun save(silent: Boolean = false) {
        val project = _state.value.project ?: return
        viewModelScope.launch {
            val saved = runCatching {
                withContext(Dispatchers.IO) {
                    store.snapshot(project.id, "autosave")
                    store.save(project)
                }
            }
            saved.onSuccess { updated ->
                _state.update { it.copy(dirty = false, lastSavedAt = System.currentTimeMillis(),
                    project = it.project?.copy(modified = updated.modified)) }
                withContext(Dispatchers.IO) { indexProject(updated) }
                if (!silent) _messages.emit("Saved")
            }.onFailure { e ->
                _state.update { it.copy(error = "Save failed: ${e.message}") }
                _messages.emit("Save failed: ${e.message}")
            }
        }
    }

    fun saveAs(newName: String) {
        val project = _state.value.project ?: return
        viewModelScope.launch {
            val copy = runCatching {
                withContext(Dispatchers.IO) { store.duplicate(project.id, newName) }
            }
            copy.onSuccess { duplicated ->
                withContext(Dispatchers.IO) { indexProject(duplicated) }
                _messages.emit("Saved a copy as '${duplicated.name}'")
            }.onFailure { _messages.emit("Save As failed: ${it.message}") }
        }
    }

    fun renameProject(newName: String) {
        mutate { it.copy(name = newName) }
        save(silent = true)
    }

    // ------------------------------------------------------------- undo/redo

    fun undo() {
        val st = _state.value
        val project = st.project ?: return
        if (undoStack.isEmpty()) {
            _messages.tryEmit("Nothing to undo")
            return
        }
        redoStack.addLast(project)
        val previous = undoStack.removeLast()
        _state.update {
            it.copy(
                project = previous,
                dirty = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = true,
                undoDepth = undoStack.size,
                redoDepth = redoStack.size,
                selectedObjectId = previous.scene(st.activeSceneId ?: "")?.let { sc ->
                    sc.objectById(st.selectedObjectId)?.id
                }
            )
        }
    }

    fun redo() {
        val st = _state.value
        val project = st.project ?: return
        if (redoStack.isEmpty()) {
            _messages.tryEmit("Nothing to redo")
            return
        }
        undoStack.addLast(project)
        val next = redoStack.removeLast()
        _state.update {
            it.copy(
                project = next,
                dirty = true,
                canUndo = true,
                canRedo = redoStack.isNotEmpty(),
                undoDepth = undoStack.size,
                redoDepth = redoStack.size
            )
        }
    }

    private fun pushUndo(project: Project) {
        undoStack.addLast(project)
        while (undoStack.size > undoLimit) undoStack.removeFirst()
        redoStack.clear()
    }

    /**
     * Applies [change] to the project. Pass a [coalesceKey] for continuous edits
     * (sliders, drag) so a whole gesture becomes a single undo step.
     */
    fun mutate(coalesceKey: String? = null, change: (Project) -> Project) {
        val current = _state.value.project ?: return
        if (coalesceKey == null || coalesceKey != coalescingKey) {
            pushUndo(current)
            coalescingKey = coalesceKey
            coalesceStart = current
        }
        val updated = change(current).touch()
        _state.update {
            it.copy(
                project = updated,
                dirty = true,
                canUndo = true,
                canRedo = false,
                undoDepth = undoStack.size,
                redoDepth = 0
            )
        }
    }

    /** Ends a coalesced gesture (call on drag end). */
    fun endCoalesce() {
        coalescingKey = null
        coalesceStart = null
    }

    // ------------------------------------------------------------- selection

    fun selectObject(id: String?) {
        _state.update { it.copy(selectedObjectId = id, selectionRevision = it.selectionRevision + 1) }
    }

    fun selectAsset(id: String?) = _state.update { it.copy(selectedAssetId = id) }
    fun selectGraph(id: String?) = _state.update { it.copy(selectedGraphId = id) }
    fun selectScript(id: String?) = _state.update { it.copy(selectedScriptId = id) }

    fun setActiveScene(sceneId: String) {
        _state.update {
            it.copy(activeSceneId = sceneId, selectedObjectId = null,
                selectionRevision = it.selectionRevision + 1)
        }
    }

    fun setStatus(message: String?) = _state.update { it.copy(status = message) }
    fun clearError() = _state.update { it.copy(error = null) }

    fun setPlaying(playing: Boolean, paused: Boolean = false) =
        _state.update { it.copy(playing = playing, paused = paused) }

    // -------------------------------------------------------------- scenes

    fun addScene(name: String = "Scene") {
        mutate { project ->
            val dimension = if (ProjectKind.is3D(project.kind)) "3d" else "2d"
            val scene = Scene(name = uniqueSceneName(project, name), dimension = dimension)
            project.copy(scenes = project.scenes + scene)
        }
    }

    private fun uniqueSceneName(project: Project, base: String): String {
        var name = base
        var i = 2
        while (project.scenes.any { it.name == name }) { name = "$base $i"; i++ }
        return name
    }

    fun renameScene(sceneId: String, newName: String) = mutate { project ->
        project.copy(scenes = project.scenes.map { if (it.id == sceneId) it.copy(name = newName) else it })
    }

    fun deleteScene(sceneId: String) {
        val project = _state.value.project ?: return
        if (project.scenes.size <= 1) {
            _messages.tryEmit("A project needs at least one scene")
            return
        }
        mutate { p ->
            val remaining = p.scenes.filterNot { it.id == sceneId }
            p.copy(
                scenes = remaining,
                startSceneId = if (p.startSceneId == sceneId) remaining.first().id else p.startSceneId
            )
        }
        if (_state.value.activeSceneId == sceneId) {
            _state.update { it.copy(activeSceneId = it.project?.scenes?.firstOrNull()?.id) }
        }
    }

    fun duplicateScene(sceneId: String) {
        val project = _state.value.project ?: return
        val scene = project.scene(sceneId) ?: return
        val idMap = scene.objects.associate { it.id to com.ugse.studio.model.Ids.next("obj") }
        val copy = scene.copy(
            id = com.ugse.studio.model.Ids.next("scene"),
            name = uniqueSceneName(project, scene.name + " Copy"),
            objects = scene.objects.map { obj ->
                obj.copy(id = idMap[obj.id] ?: obj.id, parentId = obj.parentId?.let { idMap[it] })
            }
        )
        mutate { it.copy(scenes = it.scenes + copy) }
    }

    fun setStartScene(sceneId: String) = mutate { it.copy(startSceneId = sceneId) }

    // -------------------------------------------------------------- objects

    fun addObject(template: GameObject) {
        val st = _state.value
        val sceneId = st.activeSceneId ?: return
        val obj = template.copy(
            id = com.ugse.studio.model.Ids.next("obj"),
            order = (st.activeScene?.objects?.size ?: 0)
        )
        mutate { project ->
            project.copy(scenes = project.scenes.map {
                if (it.id == sceneId) it.withObject(obj) else it
            })
        }
        selectObject(obj.id)
    }

    fun addObjectAt(template: GameObject, position: Vec3) =
        addObject(template.copy(position = position))

    fun updateObject(id: String, coalesceKey: String? = null, change: (GameObject) -> GameObject) {
        val sceneId = _state.value.activeSceneId ?: return
        mutate(coalesceKey) { project ->
            project.copy(scenes = project.scenes.map { scene ->
                if (scene.id != sceneId) scene
                else {
                    val obj = scene.objectById(id) ?: return@map scene
                    scene.withObject(change(obj))
                }
            })
        }
    }

    fun deleteObject(id: String) {
        val st = _state.value
        val sceneId = st.activeSceneId ?: return
        mutate { project ->
            project.copy(scenes = project.scenes.map {
                if (it.id == sceneId) it.withoutObject(id) else it
            })
        }
        if (st.selectedObjectId == id) selectObject(null)
    }

    fun duplicateObject(id: String) {
        val st = _state.value
        val scene = st.activeScene ?: return
        val source = scene.objectById(id) ?: return
        val obj = source.copy(
            id = com.ugse.studio.model.Ids.next("obj"),
            name = "${source.name} Copy",
            position = source.position + Vec3(0.5f, 0.5f, 0f),
            order = scene.objects.size
        )
        mutate { project ->
            project.copy(scenes = project.scenes.map {
                if (it.id == scene.id) it.withObject(obj) else it
            })
        }
        selectObject(obj.id)
    }

    fun renameObject(id: String, name: String) = updateObject(id) { it.copy(name = name) }

    fun setObjectActive(id: String, active: Boolean) = updateObject(id) { it.copy(active = active) }
    fun setObjectVisible(id: String, visible: Boolean) = updateObject(id) { it.copy(visible = visible) }
    fun setObjectLocked(id: String, locked: Boolean) = updateObject(id) { it.copy(locked = locked) }

    fun transformObject(
        id: String,
        position: Vec3? = null,
        rotation: Vec3? = null,
        scale: Vec3? = null,
        coalesceKey: String? = null
    ) = updateObject(id, coalesceKey) { obj ->
        obj.copy(
            position = position ?: obj.position,
            rotation = rotation ?: obj.rotation,
            scale = scale ?: obj.scale
        )
    }

    fun reparentObject(id: String, newParentId: String?) {
        val scene = _state.value.activeScene ?: return
        val obj = scene.objectById(id) ?: return
        if (!obj.canParentTo(newParentId, scene)) {
            viewModelScope.launch { _messages.emit("Cannot parent an object to its own child") }
            return
        }
        updateObject(id) { it.copy(parentId = newParentId) }
    }

    fun moveObjectOrder(id: String, delta: Int) {
        val scene = _state.value.activeScene ?: return
        val ordered = scene.rootEntities().toMutableList()
        val idx = ordered.indexOfFirst { it.id == id }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, ordered.size - 1)
        if (target == idx) return
        val obj = ordered.removeAt(idx)
        ordered.add(target, obj)
        mutate { project ->
            project.copy(scenes = project.scenes.map { s ->
                if (s.id != scene.id) s else {
                    val newObjects = ordered.mapIndexed { i, o -> o.copy(order = i) }
                    s.copy(objects = newObjects)
                }
            })
        }
    }

    // ----------------------------------------------------------- components

    fun addComponent(objectId: String, type: String) {
        val scene = _state.value.activeScene ?: return
        val obj = scene.objectById(objectId) ?: return
        if (obj.components.any { ComponentCodec.typeOf(it) == type }) {
            viewModelScope.launch { _messages.emit("${ComponentCodec.label(type)} is already on this object") }
            return
        }
        val component: Component = when (type) {
            "script" -> com.ugse.studio.model.ScriptComponent()
            else -> ComponentCodec.createDefault(type)
        }
        updateObject(objectId) { it.addComponent(component) }
    }

    fun removeComponent(objectId: String, component: Component) =
        updateObject(objectId) { it.removeComponent(component) }

    fun replaceComponent(objectId: String, old: Component, new: Component, coalesceKey: String? = null) =
        updateObject(objectId, coalesceKey) { it.replaceComponent(old, new) }

    // -------------------------------------------------------------- assets

    fun addAsset(asset: AssetRef) = mutate { project ->
        project.copy(assets = project.assets + asset)
    }

    fun renameAsset(assetId: String, name: String) = mutate { project ->
        project.copy(assets = project.assets.map { if (it.id == assetId) it.copy(name = name) else it })
    }

    fun deleteAsset(assetId: String) {
        mutate { project ->
            project.copy(
                assets = project.assets.filterNot { it.id == assetId },
                materials = project.materials.map {
                    if (it.textureAssetId == assetId) it.copy(textureAssetId = null) else it
                }
            )
        }
    }

    fun updateAssetMeta(assetId: String, key: String, value: String) = mutate { project ->
        project.copy(assets = project.assets.map {
            if (it.id == assetId) it.copy(meta = it.meta + (key to value)) else it
        })
    }

    // ------------------------------------------------------------ materials

    fun addMaterial(material: Material) = mutate { project ->
        project.copy(materials = project.materials + material)
    }

    fun updateMaterial(id: String, coalesceKey: String? = null, change: (Material) -> Material) =
        mutate(coalesceKey) { project ->
            project.copy(materials = project.materials.map { if (it.id == id) change(it) else it })
        }

    fun deleteMaterial(id: String) = mutate { project ->
        project.copy(
            materials = project.materials.filterNot { it.id == id },
            scenes = project.scenes.map { scene ->
                scene.copy(objects = scene.objects.map { obj ->
                    obj.copy(components = obj.components.map { c ->
                        if (c is com.ugse.studio.model.MeshRenderer && c.materialId == id) c.copy(materialId = null) else c
                    })
                })
            }
        )
    }

    // -------------------------------------------------------------- scripts

    fun addScript(name: String = "Behaviour", language: String = ScriptLanguage.KOTLIN) {
        val script = ScriptFile(
            name = uniqueScriptName(name),
            language = language,
            source = when (language) {
                ScriptLanguage.GRAPH -> ""
                else -> Templates.scriptTemplate(name)
            }
        )
        mutate { it.copy(scripts = it.scripts + script) }
        selectScript(script.id)
    }

    private fun uniqueScriptName(base: String): String {
        val project = _state.value.project ?: return base
        var name = base
        var i = 2
        while (project.scripts.any { it.name == name }) { name = "$base $i"; i++ }
        return name
    }

    fun updateScriptSource(scriptId: String, source: String) {
        mutate("script-$scriptId") { project ->
            project.copy(scripts = project.scripts.map {
                if (it.id == scriptId) it.copy(source = source, modified = System.currentTimeMillis()) else it
            })
        }
    }

    fun renameScript(scriptId: String, name: String) = mutate { project ->
        project.copy(scripts = project.scripts.map { if (it.id == scriptId) it.copy(name = name) else it })
    }

    fun deleteScript(scriptId: String) = mutate { project ->
        project.copy(
            scripts = project.scripts.filterNot { it.id == scriptId },
            scenes = project.scenes.map { scene ->
                scene.copy(objects = scene.objects.map { obj ->
                    obj.copy(components = obj.components.map { c ->
                        if (c is com.ugse.studio.model.ScriptComponent)
                            c.copy(scriptIds = c.scriptIds - scriptId) else c
                    })
                })
            }
        )
    }

    fun attachScript(objectId: String, scriptId: String) {
        val obj = _state.value.activeScene?.objectById(objectId) ?: return
        val existing = obj.component<com.ugse.studio.model.ScriptComponent>()
        if (existing == null) {
            updateObject(objectId) {
                it.addComponent(com.ugse.studio.model.ScriptComponent(scriptIds = listOf(scriptId)))
            }
        } else {
            if (existing.scriptIds.contains(scriptId)) return
            replaceComponent(objectId, existing, existing.copy(scriptIds = existing.scriptIds + scriptId))
        }
    }

    fun detachScript(objectId: String, scriptId: String) {
        val obj = _state.value.activeScene?.objectById(objectId) ?: return
        val existing = obj.component<com.ugse.studio.model.ScriptComponent>() ?: return
        replaceComponent(objectId, existing, existing.copy(scriptIds = existing.scriptIds - scriptId))
    }

    // --------------------------------------------------------------- graphs

    fun addGraph(name: String = "New Behaviour") {
        val template = Templates.starterGraph(name)
        mutate { it.copy(graphs = it.graphs + template) }
        selectGraph(template.id)
    }

    fun updateGraph(graphId: String, coalesceKey: String? = null, change: (VisualGraph) -> VisualGraph) =
        mutate(coalesceKey) { project ->
            project.copy(graphs = project.graphs.map {
                if (it.id == graphId) change(it).copy(modified = System.currentTimeMillis()) else it
            })
        }

    fun moveNode(graphId: String, nodeId: String, x: Float, y: Float) =
        updateGraph(graphId, "node-$nodeId") { graph ->
            graph.copy(nodes = graph.nodes.map { if (it.id == nodeId) it.copy(x = x, y = y) else it })
        }

    fun addNode(graphId: String, type: String, x: Float, y: Float) {
        val node = GraphNode(type = type, x = x, y = y)
        updateGraph(graphId) { it.copy(nodes = it.nodes + node) }
    }

    fun removeNode(graphId: String, nodeId: String) = updateGraph(graphId) { graph ->
        graph.copy(
            nodes = graph.nodes.filterNot { it.id == nodeId },
            edges = graph.edges.filterNot { it.fromNode == nodeId || it.toNode == nodeId }
        )
    }

    fun setNodeValue(graphId: String, nodeId: String, key: String, value: String, coalesce: Boolean = true) =
        updateGraph(graphId, if (coalesce) "nodeval-$nodeId-$key" else null) { graph ->
            graph.copy(nodes = graph.nodes.map {
                if (it.id == nodeId) it.copy(values = it.values + (key to value)) else it
            })
        }

    fun connect(graphId: String, fromNode: String, fromPort: String, toNode: String, toPort: String) {
        if (fromNode == toNode) return
        updateGraph(graphId) { graph ->
            // One connection per input port; flow outputs are single-use too.
            val filtered = graph.edges.filterNot {
                (it.toNode == toNode && it.toPort == toPort) ||
                    (it.fromNode == fromNode && it.fromPort == fromPort)
            }
            graph.copy(
                edges = filtered +
                    GraphEdge(fromNode = fromNode, fromPort = fromPort, toNode = toNode, toPort = toPort)
            )
        }
    }

    fun disconnect(graphId: String, edgeId: String) = updateGraph(graphId) { graph ->
        graph.copy(edges = graph.edges.filterNot { it.id == edgeId })
    }

    fun addGraphVariable(graphId: String, name: String, type: String, initial: String) =
        updateGraph(graphId) { graph ->
            graph.copy(variables = graph.variables + com.ugse.studio.model.GraphVariable(name, type, initial))
        }

    fun removeGraphVariable(graphId: String, name: String) = updateGraph(graphId) { graph ->
        graph.copy(variables = graph.variables.filterNot { it.name == name })
    }

    // ------------------------------------------------------------ animation

    fun addClip(clip: AnimationClip) = mutate { it.copy(clips = it.clips + clip) }

    fun updateClip(clipId: String, coalesceKey: String? = null, change: (AnimationClip) -> AnimationClip) =
        mutate(coalesceKey) { project ->
            project.copy(clips = project.clips.map { if (it.id == clipId) change(it) else it })
        }

    fun deleteClip(clipId: String) = mutate { it.copy(clips = it.clips.filterNot { it.id == clipId }) }

    fun addKeyframe(clipId: String, path: String, key: Keyframe) = updateClip(clipId) { clip ->
        val tracks = clip.tracks.toMutableList()
        val idx = tracks.indexOfFirst { it.path == path }
        if (idx >= 0) {
            val track = tracks[idx]
            val keys = (track.keys.filterNot { kotlin.math.abs(it.time - key.time) < 0.001f } + key)
                .sortedBy { it.time }
            tracks[idx] = track.copy(keys = keys)
        } else {
            tracks.add(AnimationTrack(path = path, keys = listOf(key)))
        }
        clip.copy(tracks = tracks)
    }

    fun moveKeyframe(clipId: String, path: String, index: Int, newTime: Float) =
        updateClip(clipId, "key-$clipId-$path-$index") { clip ->
            clip.copy(tracks = clip.tracks.map { track ->
                if (track.path != path) track else {
                    val keys = track.keys.toMutableList()
                    if (index in keys.indices) {
                        keys[index] = keys[index].copy(time = newTime.coerceAtLeast(0f))
                    }
                    track.copy(keys = keys.sortedBy { it.time })
                }
            })
        }

    fun removeKeyframe(clipId: String, path: String, index: Int) = updateClip(clipId) { clip ->
        clip.copy(tracks = clip.tracks.map { track ->
            if (track.path != path) track else track.copy(keys = track.keys.filterIndexed { i, _ -> i != index })
        })
    }

    // -------------------------------------------------------------- tiles

    fun paintTile(objectId: String, layerIndex: Int, x: Int, y: Int, tileId: Int, coalesce: Boolean = true) {
        val obj = _state.value.activeScene?.objectById(objectId) ?: return
        val tilemap = obj.component<com.ugse.studio.model.TilemapRenderer>() ?: return
        updateObject(objectId, if (coalesce) "tile-$objectId-$layerIndex" else null) { gameObject ->
            val component = gameObject.component<com.ugse.studio.model.TilemapRenderer>() ?: return@updateObject gameObject
            val layers = component.layers.toMutableList()
            if (layerIndex !in layers.indices) return@updateObject gameObject
            val layer = layers[layerIndex]
            val cells = layer.cells.toMutableMap()
            val key = "$x,$y"
            if (tileId <= 0) cells.remove(key) else cells[key] = tileId
            layers[layerIndex] = layer.copy(cells = cells)
            gameObject.replaceComponent(component, component.copy(layers = layers))
        }
    }

    fun addTileLayer(objectId: String, name: String) {
        val obj = _state.value.activeScene?.objectById(objectId) ?: return
        val tilemap = obj.component<com.ugse.studio.model.TilemapRenderer>() ?: return
        updateObject(objectId) {
            it.replaceComponent(tilemap, tilemap.copy(layers = tilemap.layers + TileLayer(name)))
        }
    }

    fun removeTileLayer(objectId: String, index: Int) {
        val obj = _state.value.activeScene?.objectById(objectId) ?: return
        val tilemap = obj.component<com.ugse.studio.model.TilemapRenderer>() ?: return
        if (tilemap.layers.size <= 1) return
        updateObject(objectId) {
            it.replaceComponent(
                tilemap,
                tilemap.copy(layers = tilemap.layers.filterIndexed { i, _ -> i != index })
            )
        }
    }

    fun resizeTilemap(objectId: String, tileWidth: Int, tileHeight: Int) {
        val obj = _state.value.activeScene?.objectById(objectId) ?: return
        val tilemap = obj.component<com.ugse.studio.model.TilemapRenderer>() ?: return
        updateObject(objectId) {
            it.replaceComponent(tilemap, tilemap.copy(tileWidth = tileWidth, tileHeight = tileHeight))
        }
    }

    // -------------------------------------------------------------- settings

    fun updateSettings(coalesceKey: String? = null, change: (com.ugse.studio.model.ProjectSettings) -> com.ugse.studio.model.ProjectSettings) =
        mutate(coalesceKey) { it.copy(settings = change(it.settings)) }

    fun updateSceneSettings(sceneId: String, coalesceKey: String? = null, change: (Scene) -> Scene) =
        mutate(coalesceKey) { project ->
            project.copy(scenes = project.scenes.map { if (it.id == sceneId) change(it) else it })
        }

    // ---------------------------------------------------------- project mgmt

    fun createProject(name: String, kind: String, templateId: String): Project {
        val project = Templates.createProject(name, kind, templateId)
        setProject(project, markDirty = true)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                store.save(project)
                indexProject(project, touchOpened = true)
                prefs.setLastProject(project.id)
            }
            _messages.emit("Created '${project.name}'")
        }
        return project
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                store.delete(projectId)
                database.projectDao().delete(projectId)
            }
            _messages.emit("Project deleted")
            if (activeProjectId == projectId) _state.update { UiState() }
        }
    }

    fun duplicateProject(projectId: String, newName: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val copy = store.duplicate(projectId, newName)
                    indexProject(copy)
                    copy
                }
            }.onSuccess { _messages.emit("Duplicated as '${it.name}'") }
                .onFailure { _messages.emit("Duplicate failed: ${it.message}") }
        }
    }

    fun projectSize(projectId: String): Long =
        (store.root.listFiles() ?: emptyArray()).filter { it.name == projectId }
            .sumOf { dir -> dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }

    /** Indexes the project in Room so the dashboard can list it without parsing. */
    suspend fun indexProject(project: Project, touchOpened: Boolean = false) {
        val existing = database.projectDao().byId(project.id)
        val thumb = store.thumbnail(project.id)?.absolutePath
        val totalBytes = projectSize(project.id)
        database.projectDao().upsert(
            ProjectEntity(
                id = project.id,
                name = project.name,
                kind = project.kind,
                createdAt = project.created,
                modifiedAt = project.modified,
                lastOpenedAt = if (touchOpened) System.currentTimeMillis()
                else existing?.lastOpenedAt ?: System.currentTimeMillis(),
                sceneCount = project.scenes.size,
                assetCount = project.assets.size,
                thumbnailPath = thumb,
                favorite = existing?.favorite ?: false,
                totalBytes = totalBytes
            )
        )
    }

    fun toggleFavorite(projectId: String, favorite: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            database.projectDao().setFavorite(projectId, favorite)
        }
    }

    fun recordBuild(record: BuildRecordEntity) {
        viewModelScope.launch(Dispatchers.IO) { database.buildDao().insert(record) }
    }

    /** Rebuilds the Room index from disk (used on first launch / repair). */
    suspend fun rebuildIndex() = withContext(Dispatchers.IO) {
        for (id in store.listProjectIds()) {
            runCatching { indexProject(store.load(id)) }
        }
    }

    fun importProject(file: File, renameTo: String? = null) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = file.inputStream().use { it.readBytes() }
                    val imported = if (isZip(bytes)) {
                        store.importZip(bytes.inputStream(), renameTo)
                    } else {
                        val text = String(bytes, Charsets.UTF_8)
                        val parsed = com.ugse.studio.core.ProjectCodec.parse(text)
                        val newId = com.ugse.studio.model.Ids.next("project")
                        val copy = parsed.copy(
                            id = newId,
                            name = renameTo ?: parsed.name,
                            modified = System.currentTimeMillis()
                        )
                        store.save(copy)
                    }
                    indexProject(imported)
                    imported
                }
            }.onSuccess { project ->
                _state.update { it.copy(isLoading = false) }
                _messages.emit("Imported '${project.name}'")
                openProject(project.id)
            }.onFailure {
                _state.update { it.copy(isLoading = false, error = it.error ?: "Import failed") }
                _messages.emit("Import failed: ${it.message}")
            }
        }
    }

    fun exportProject(file: File) {
        val project = _state.value.project ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    store.save(project)
                    file.outputStream().use { store.exportZip(project.id, it) }
                }
            }.onSuccess { _messages.emit("Exported to ${file.name}") }
                .onFailure { _messages.emit("Export failed: ${it.message}") }
        }
    }

    fun restoreVersion(projectId: String, version: ProjectStore.VersionInfo) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { store.restoreVersion(projectId, version) }
            }.onSuccess { project ->
                _state.update {
                    it.copy(project = project, activeSceneId = project.startScene?.id, dirty = false)
                }
                _messages.emit("Restored version from ${version.displayName}")
            }.onFailure { _messages.emit("Restore failed: ${it.message}") }
        }
    }

    fun listVersions(projectId: String, onResult: (List<ProjectStore.VersionInfo>) -> Unit) {
        viewModelScope.launch {
            val versions = withContext(Dispatchers.IO) { store.versions(projectId) }
            onResult(versions)
        }
    }

    /** Import a `.ugsproj` bundle (zip) and open it. */
    fun importProjectZip(file: File, renameTo: String? = null) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    file.inputStream().use { store.importZip(it, renameTo) }
                }
            }.onSuccess { project ->
                withContext(Dispatchers.IO) { indexProject(project, touchOpened = true) }
                openProject(project.id)
                _messages.emit("Imported '${project.name}'")
            }.onFailure { _messages.emit("Import failed: ${it.message}") }
        }
    }

    /** Import a bare `project.json` (legacy/exported project data). */
    fun importProjectJson(file: File) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val project = com.ugse.studio.core.ProjectCodec.fromJson(
                        com.ugse.studio.core.JsonParser.parseObject(file.readText())
                    )
                    store.save(project)
                    store.load(project.id)
                }
            }.onSuccess { project ->
                withContext(Dispatchers.IO) { indexProject(project, touchOpened = true) }
                openProject(project.id)
                _messages.emit("Imported '${project.name}'")
            }.onFailure { _messages.emit("Import failed: ${it.message}") }
        }
    }

    // ------------------------------------------------------------------ assets

    /** Copies a picked document into the project bundle and registers it. */
    fun importAsset(
        projectId: String,
        source: File,
        displayName: String,
        type: String,
        onDone: (AssetRef?) -> Unit = {}
    ) {
        viewModelScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val ref = store.importAsset(projectId, source.inputStream(), displayName, type)
                    mutate(change = { project -> project.copy(assets = project.assets + ref) })
                    ref
                }
            }
            outcome.onSuccess { ref ->
                save(silent = true)
                _messages.emit("Imported ${ref.name}")
                onDone(ref)
            }.onFailure { e ->
                _state.update { it.copy(error = "Import failed: ${e.message}") }
                _messages.emit("Import failed: ${e.message}")
                onDone(null)
            }
        }
    }

    fun exportAsset(projectId: String, assetId: String, target: File): Boolean {
        return runCatching {
            val asset = _state.value.project?.asset(assetId) ?: return false
            val source = store.assetPath(projectId, asset.path) ?: return false
            source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            _messages.tryEmit("Exported ${asset.name}")
            true
        }.getOrElse {
            _messages.tryEmit("Export failed: ${it.message}")
            false
        }
    }

    /** Writes a generated PNG inside the project bundle and registers it. */
    fun addGeneratedImage(projectId: String, name: String, png: ByteArray, type: String = "sprite") {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val ref = store.importAsset(projectId, png.inputStream(), name, type)
                    mutate(change = { project -> project.copy(assets = project.assets + ref) })
                    ref
                }
            }.onSuccess { save(silent = true); _messages.emit("Added ${it.name}") }
                .onFailure { _messages.emit("Could not add image: ${it.message}") }
        }
    }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    override fun onCleared() {
        super.onCleared()
        val project = _state.value.project ?: return
        if (_state.value.dirty) {
            runCatching { store.save(project) }
        }
    }
}
