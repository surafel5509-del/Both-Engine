package com.ugse.studio.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.BuildConfig
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.UgseColors

/**
 * First-run screen: what the studio is, what it does *not* do, and the storage
 * disclosure required before any project is created.
 */
@Composable
fun WelcomeScreen(onStart: () -> Unit) {
    val context = LocalContext.current
    val version = BuildConfig.VERSION_NAME
    val infinite = rememberInfiniteTransition(label = "glow")
    val phase by infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )

    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(
                colors = listOf(
                    UgseColors.Primary.copy(alpha = 0.22f + phase * 0.08f),
                    UgseColors.Background
                ),
                radius = 1400f
            )
        )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Subtle grid so the intro reads as an editor, not a splash screen.
            val step = 56.dp.toPx()
            var x = 0f
            while (x < size.width) {
                drawLine(UgseColors.Border.copy(alpha = 0.18f), Offset(x, 0f), Offset(x, size.height))
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(UgseColors.Border.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y))
                y += step
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Box(
                Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(UgseColors.Primary, UgseColors.Accent)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("UGSE", color = Color.White, fontSize = 22.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            Spacer(Modifier.height(28.dp))
            Text(
                "Ultimate Game Studio",
                style = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Engine v$version  ·  2D & 3D  ·  on-device",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(22.dp))
            Text(
                "Design levels, write behaviour, inspect physics and export a real " +
                    "Android Studio project or APK — all on your phone or tablet.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(32.dp))

            Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                FeatureRow(Icons.Default.Layers, "Real engine",
                    "OpenGL ES 3.0 renderer, 2D/3D physics, particles, animation and a script runtime that actually executes.")
                FeatureRow(Icons.Default.Code, "Scripts & graphs",
                    "The UGSE scripting language and a visual node editor that compile to the same runtime.")
                FeatureRow(Icons.Default.Smartphone, "Playable on device",
                    "Press play to run your game in the viewport with FPS, console and touch controls.")
                FeatureRow(Icons.Default.RocketLaunch, "Honest export",
                    "Generates a complete Gradle project you can build, or requests a signed APK from a build server you configure.")
                FeatureRow(Icons.Default.Security, "Private by design",
                    "No accounts, no analytics, no network calls. Projects stay in app-private storage.")
            }

            Spacer(Modifier.height(32.dp))
            PrimaryButton("Start creating", Modifier.fillMaxWidth().height(52.dp)) { onStart() }
            Spacer(Modifier.height(14.dp))
            Text(
                "Everything you import stays on ${context.packageName}. " +
                    "Files are only read when you pick them and only written when you export.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, description: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
            .padding(14.dp)
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(3.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
