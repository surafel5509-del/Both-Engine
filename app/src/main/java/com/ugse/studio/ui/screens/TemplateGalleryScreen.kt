package com.ugse.studio.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.editor.Templates
import com.ugse.studio.model.ProjectKind
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.StudioTextField
import com.ugse.studio.ui.TextInputDialog

/**
 * Template / sample gallery. Creating a project here runs the real template
 * builder, writes the bundle to disk and opens the editor on the new id.
 */
@Composable
fun TemplateGalleryScreen(
    editor: EditorViewModel,
    onCreated: (String, Boolean) -> Unit,
    onBack: () -> Unit
) {
    var customising by remember { mutableStateOf<Templates.TemplateInfo?>(null) }
    var filter by remember { mutableStateOf("all") }

    val templates = Templates.all.filter {
        when (filter) {
            "2d" -> it.kind == ProjectKind.TWO_D
            "3d" -> it.kind == ProjectKind.THREE_D
            "samples" -> it.isSample
            "starters" -> !it.isSample
            else -> true
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 10.dp, end = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
            }
            Column(Modifier.weight(1f)) {
                Text("New project", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${Templates.samples.size} playable samples · ${Templates.starters.size} starters",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(listOf(
                "all" to "All", "samples" to "Samples", "starters" to "Starters",
                "2d" to "2D", "3d" to "3D"
            )) { (key, label) ->
                Chip(label, selected = filter == key) { filter = key }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(templates, key = { it.id }) { template ->
                TemplateCard(template) { customising = template }
            }
        }
    }

    customising?.let { template ->
        TextInputDialog(
            title = "Create from '${template.name}'",
            initial = template.name.removePrefix("Sample: "),
            label = "Project name",
            confirmText = "Create",
            onDismiss = { customising = null },
            onConfirm = { name ->
                customising = null
                val project = editor.createProject(name, template.kind, template.id)
                onCreated(project.id, project.kind == ProjectKind.THREE_D)
            }
        )
    }
}

@Composable
private fun TemplateCard(template: Templates.TemplateInfo, onClick: () -> Unit) {
    val accent = Color(template.accent)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.18f), MaterialTheme.colorScheme.surface)
                )
            )
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) { Text(template.emoji, fontSize = 22.sp) }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(template.name, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.size(8.dp))
                if (template.isSample) Badge("PLAYABLE", accent)
            }
            Spacer(Modifier.height(3.dp))
            Text(
                template.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(8.dp))
        Badge(if (template.kind == ProjectKind.THREE_D) "3D" else "2D", accent)
    }
}
