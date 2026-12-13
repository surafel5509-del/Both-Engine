package com.ugse.studio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.data.StoreInstallEntity
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.UgseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Free content library.
 *
 * This deliberately ships **no paid items**: a purchase flow would need a real
 * payment provider (Google Play Billing) with verified purchases, and without
 * one the studio would be promising a transaction it cannot perform. Everything
 * listed here is free, generated on device, and installed into the open project
 * by the same code path the asset importer uses.
 */
@Composable
fun AssetStoreScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val app = UgseApplication.instance
    val scope = rememberCoroutineScope()
    val state by editor.state.collectAsState()
    val installed by remember { app.database.storeInstallDao().observeAll() }
        .collectAsState(initial = emptyList())
    var category by remember { mutableStateOf("all") }
    var status by remember { mutableStateOf<String?>(null) }

    val installedIds = installed.map { it.assetPackId }.toSet()
    val visible = Catalog.packs.filter { category == "all" || it.category == category }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Content library", style = MaterialTheme.typography.titleMedium)
                Text("Free packs generated on device · no purchases, no accounts",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        StatusBar(status)

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("all" to "All", "sprites" to "Sprites", "audio" to "Audio", "tiles" to "Tiles")
                .forEach { (key, label) ->
                    Chip(label, selected = category == key) { category = key }
                }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(visible) { pack ->
                PackCard(
                    pack = pack,
                    installed = pack.id in installedIds,
                    onInstall = {
                        val project = state.project
                        if (project == null) {
                            status = "Open a project first so the pack has somewhere to go"
                            return@PackCard
                        }
                        scope.launch {
                            status = "Installing ${pack.name}…"
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val files = ContentPacks.generate(pack, app.projectStore, project.id)
                                    val type = if (pack.category == "audio")
                                        com.ugse.studio.model.AssetType.Sound
                                    else com.ugse.studio.model.AssetType.Sprite
                                    // Write into the bundle first, then register once so a
                                    // 10-file pack is a single undo step and a single save.
                                    val refs = files.map { (name, bytes) ->
                                        app.projectStore.importAsset(
                                            project.id, bytes.inputStream(), name, type
                                        )
                                    }
                                    editor.mutate { current ->
                                        current.copy(assets = current.assets + refs)
                                    }
                                    refs.size
                                }
                            }
                            result.onSuccess { count ->
                                app.database.storeInstallDao().insert(
                                    StoreInstallEntity(
                                        assetPackId = pack.id,
                                        name = pack.name,
                                        category = pack.category,
                                        installedAt = System.currentTimeMillis(),
                                        projectId = project.id
                                    )
                                )
                                editor.save(silent = true)
                                status = "${pack.name}: $count asset(s) added to '${project.name}'"
                            }.onFailure {
                                status = "Install failed: ${it.message}"
                            }
                        }
                    }
                )
            }
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, null, Modifier.size(16.dp), tint = UgseColors.Warning)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Paid packs are disabled. Selling content requires a payment provider " +
                                "(Google Play Billing) with server-side purchase verification, which this " +
                                "offline studio does not integrate. The store therefore only offers free, " +
                                "locally generated packs - nothing is charged and nothing is uploaded.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PackCard(pack: Catalog.Pack, installed: Boolean, onInstall: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(listOf(Color(pack.accent).copy(alpha = 0.18f),
                    MaterialTheme.colorScheme.surface))
            )
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                .background(Color(pack.accent).copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) { Text(pack.emoji, fontSize = 20.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pack.name, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.width(6.dp))
                Badge("FREE", UgseColors.Success)
                if (installed) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.Check, null, Modifier.size(13.dp), tint = UgseColors.Success)
                }
            }
            Text(pack.description, style = MaterialTheme.typography.bodySmall)
            Text("${pack.items} files · ${pack.sizeLabel}", style = MaterialTheme.typography.bodySmall,
                color = UgseColors.TextFaint)
        }
        SecondaryButton(if (installed) "Reinstall" else "Install",
            icon = Icons.Default.Download) { onInstall() }
    }
}

/**
 * Catalogue metadata. Generation lives in [ContentPacks] so the UI stays a view.
 */
object Catalog {
    data class Pack(
        val id: String,
        val name: String,
        val description: String,
        val category: String,
        val emoji: String,
        val accent: Long,
        val items: Int,
        val sizeLabel: String
    )

    val packs = listOf(
        Pack("pack-neon-sprites", "Neon Sprite Set",
            "Twelve flat-colour character and prop sprites with soft outlines.",
            "sprites", "🟣", 0xFF6C63FF, 12, "~180 KB"),
        Pack("pack-pixel-platforms", "Pixel Platform Tiles",
            "A 6-tile platform palette: grass, dirt, stone, metal, ice and lava.",
            "tiles", "🧱", 0xFF2ECC71, 6, "~60 KB"),
        Pack("pack-ui-kit", "UI Kit",
            "Buttons, bars and panel backgrounds sized for touch controls.",
            "sprites", "🎛️", 0xFF00D9FF, 8, "~120 KB"),
        Pack("pack-space-shooter", "Space Shooter Set",
            "Ship, bullets, enemies and starfield cards for a top-down shooter.",
            "sprites", "🚀", 0xFFE74C3C, 10, "~150 KB"),
        Pack("pack-gradient-skyboxes", "Gradient Skyboxes",
            "Six vertical gradients tuned for dusk, dawn, night and desert scenes.",
            "sprites", "🌅", 0xFFF39C12, 6, "~90 KB"),
        Pack("pack-tone-audio", "Tone Audio Pack",
            "Generated tone clips (beeps, pickups, hits) you can wire to Audio Sources.",
            "audio", "🔊", 0xFF9B59B6, 5, "~200 KB")
    )
}
