package com.ugse.studio.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.ui.screens.AssetStoreScreen
import com.ugse.studio.ui.screens.AssetsScreen
import com.ugse.studio.ui.screens.DashboardScreen
import com.ugse.studio.ui.screens.Editor2DScreen
import com.ugse.studio.ui.screens.Editor3DScreen
import com.ugse.studio.ui.screens.GraphEditorScreen
import com.ugse.studio.ui.screens.ProjectBrowserScreen
import com.ugse.studio.ui.screens.ScriptEditorScreen
import com.ugse.studio.ui.screens.SettingsScreen
import com.ugse.studio.ui.screens.TemplateGalleryScreen
import com.ugse.studio.ui.screens.ToolsScreen
import com.ugse.studio.ui.screens.WelcomeScreen
import com.ugse.studio.ui.screens.build.BuildScreen
import com.ugse.studio.ui.screens.project.AnimationStudioScreen
import com.ugse.studio.ui.screens.project.SceneSettingsScreen
import com.ugse.studio.ui.screens.project.VersionHistoryScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Destinations shown in the bottom bar, in order. */
enum class StudioTab(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Default.Home),
    Projects("projects", "Projects", Icons.Default.Folder),
    Editor2D("editor2d", "2D", Icons.Outlined.GridView),
    Editor3D("editor3d", "3D", Icons.Outlined.Memory),
    Assets("assets", "Assets", Icons.Default.Build),
    Settings("settings", "Settings", Icons.Default.Settings)
}

object Routes {
    const val WELCOME = "welcome"
    const val HOME = "home"
    const val PROJECTS = "projects"
    const val EDITOR_2D = "editor2d"
    const val EDITOR_3D = "editor3d"
    const val ASSETS = "assets"
    const val SETTINGS = "settings"
    const val TEMPLATES = "templates"
    const val STORE = "store"
    const val TOOLS = "tools"
    const val SCRIPT = "script"
    const val GRAPH = "graph"
    const val ANIMATION = "animation"
    const val SCENE_SETTINGS = "scene-settings"
    const val HISTORY = "history"
    const val BUILD = "build"
}

@Composable
fun UgseApp() {
    val app = com.ugse.studio.UgseApplication.instance
    val appScope = remember { CoroutineScope(Dispatchers.Main) }
    val editorViewModel: EditorViewModel = viewModel(
        factory = EditorViewModel.factory(app.projectStore, app.database, app.preferences)
    )
    val nav = rememberNavController()
    val prefsFlow = remember { app.preferences.preferences }
    val prefsOrNull by prefsFlow.collectAsState(initial = null)
    val prefs = prefsOrNull ?: com.ugse.studio.data.StudioPreferences()
    // Welcome is shown until the user acknowledges it. While DataStore is still
    // loading (`null`) we show the studio rather than flashing the intro again.
    val showWelcome = prefsOrNull?.onboardingDone == false
    val editorState by editorViewModel.state.collectAsState()

    // Persist unsaved edits when the studio is backgrounded: losing work on
    // Home/rotation would be unacceptable in an editor.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    // The observer outlives recompositions, so it must read the *current* dirty
    // flag rather than the one captured when the effect was first installed.
    val dirtyNow = androidx.compose.runtime.rememberUpdatedState(editorState.dirty)
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && dirtyNow.value) {
                editorViewModel.save(silent = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val backStackEntry by nav.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route ?: Routes.HOME
    val showBottomBar = route in setOf(
        Routes.HOME, Routes.PROJECTS, Routes.EDITOR_2D, Routes.EDITOR_3D, Routes.ASSETS, Routes.SETTINGS
    )

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (showWelcome) {
            WelcomeScreen(
                onStart = {
                    appScope.launch { app.preferences.completeOnboarding() }
                }
            )
            return@Box
        }

        Column(Modifier.fillMaxSize()) {
            NavHost(
                navController = nav,
                startDestination = Routes.HOME,
                modifier = Modifier.weight(1f),
                enterTransition = { fadeIn(tween(150)) },
                exitTransition = { fadeOut(tween(120)) }
            ) {
                composable(Routes.HOME) {
                    DashboardScreen(
                        editor = editorViewModel,
                        onOpenProject = { id, kind ->
                            editorViewModel.openProject(id)
                            // Open the editor that matches the project, otherwise a
                            // 3D sample would land in the 2D canvas and look empty.
                            val route = if (com.ugse.studio.model.ProjectKind.is3D(kind)) {
                                Routes.EDITOR_3D
                            } else {
                                Routes.EDITOR_2D
                            }
                            nav.navigate(route) { launchSingleTop = true }
                        },
                        onNavigate = { nav.navigate(it) { launchSingleTop = true } }
                    )
                }
                composable(Routes.PROJECTS) {
                    ProjectBrowserScreen(
                        editor = editorViewModel,
                        onOpen2D = { id ->
                            editorViewModel.openProject(id)
                            nav.navigate(Routes.EDITOR_2D) { launchSingleTop = true }
                        },
                        onOpen3D = { id ->
                            editorViewModel.openProject(id)
                            nav.navigate(Routes.EDITOR_3D) { launchSingleTop = true }
                        },
                        onBrowseTemplates = { nav.navigate(Routes.TEMPLATES) }
                    )
                }
                composable(Routes.EDITOR_2D) {
                    Editor2DScreen(
                        editor = editorViewModel,
                        onOpenGraph = { nav.navigate(Routes.GRAPH) },
                        onOpenScript = { nav.navigate(Routes.SCRIPT) },
                        onOpenAnimation = { nav.navigate(Routes.ANIMATION) },
                        onOpenBuild = { nav.navigate(Routes.BUILD) },
                        onOpenSceneSettings = { nav.navigate(Routes.SCENE_SETTINGS) },
                        onOpenProjects = { nav.navigate(Routes.PROJECTS) },
                        onOpenHistory = { nav.navigate(Routes.HISTORY) }
                    )
                }
                composable(Routes.EDITOR_3D) {
                    Editor3DScreen(
                        editor = editorViewModel,
                        onOpenGraph = { nav.navigate(Routes.GRAPH) },
                        onOpenScript = { nav.navigate(Routes.SCRIPT) },
                        onOpenAnimation = { nav.navigate(Routes.ANIMATION) },
                        onOpenBuild = { nav.navigate(Routes.BUILD) },
                        onOpenSceneSettings = { nav.navigate(Routes.SCENE_SETTINGS) },
                        onOpenProjects = { nav.navigate(Routes.PROJECTS) },
                        onOpenHistory = { nav.navigate(Routes.HISTORY) }
                    )
                }
                composable(Routes.ASSETS) {
                    AssetsScreen(editor = editorViewModel, onOpenStore = { nav.navigate(Routes.STORE) })
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        prefs = app.preferences,
                        onOpenTools = { nav.navigate(Routes.TOOLS) },
                        onOpenTemplates = { nav.navigate(Routes.TEMPLATES) }
                    )
                }
                composable(Routes.TEMPLATES) {
                    TemplateGalleryScreen(
                        editor = editorViewModel,
                        onCreated = { projectId, is3D ->
                            editorViewModel.openProject(projectId)
                            nav.navigate(if (is3D) Routes.EDITOR_3D else Routes.EDITOR_2D) {
                                popUpTo(Routes.PROJECTS)
                                launchSingleTop = true
                            }
                        },
                        onBack = { nav.popBackStack() }
                    )
                }
                composable(Routes.STORE) {
                    AssetStoreScreen(editor = editorViewModel, onBack = { nav.popBackStack() })
                }
                composable(Routes.TOOLS) { ToolsScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.SCRIPT) {
                    ScriptEditorScreen(editor = editorViewModel, onBack = { nav.popBackStack() })
                }
                composable(Routes.GRAPH) {
                    GraphEditorScreen(editor = editorViewModel, onBack = { nav.popBackStack() })
                }
                composable(Routes.ANIMATION) {
                    AnimationStudioScreen(editor = editorViewModel, onBack = { nav.popBackStack() })
                }
                composable(Routes.SCENE_SETTINGS) {
                    SceneSettingsScreen(editor = editorViewModel, onBack = { nav.popBackStack() })
                }
                composable(Routes.HISTORY) {
                    VersionHistoryScreen(editor = editorViewModel, onBack = { nav.popBackStack() })
                }
                composable(Routes.BUILD) {
                    BuildScreen(editor = editorViewModel, onBack = { nav.popBackStack() })
                }
            }

            if (showBottomBar) {
                StudioBottomBar(
                    current = route,
                    hasProject = editorState.project != null,
                    projectIs3D = com.ugse.studio.model.ProjectKind.is3D(
                        editorState.project?.kind ?: com.ugse.studio.model.ProjectKind.TWO_D
                    ),
                    onSelect = { tab -> nav.navigate(tab.route) { popUpTo(Routes.HOME) { saveState = true }; launchSingleTop = true } }
                )
            }
        }
    }
}

@Composable
private fun StudioBottomBar(
    current: String,
    hasProject: Boolean,
    projectIs3D: Boolean,
    onSelect: (StudioTab) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        windowInsets = WindowInsets.navigationBars
    ) {
        StudioTab.entries.forEach { tab ->
            val enabled = when (tab) {
                StudioTab.Editor2D -> hasProject && !projectIs3D
                StudioTab.Editor3D -> hasProject && projectIs3D
                else -> true
            }
            NavigationBarItem(
                selected = current == tab.route,
                enabled = enabled,
                onClick = { onSelect(tab) },
                icon = {
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        Icon(tab.icon, contentDescription = tab.label, Modifier.size(21.dp))
                    }
                },
                label = { Text(tab.label, fontSize = 10.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    disabledIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                    disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                )
            )
        }
    }
}
