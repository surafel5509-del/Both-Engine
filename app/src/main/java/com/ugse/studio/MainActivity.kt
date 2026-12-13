package com.ugse.studio

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import com.ugse.studio.ui.UgseApp
import com.ugse.studio.ui.UgseTheme

/**
 * Single activity host. All navigation is Compose-driven (see [UgseApp]);
 * the studio is dark-only by design so edge-to-edge scrims are pinned to the
 * palette instead of following the system bar theme.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Long editing sessions should not dim the screen mid-drag.
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        setContent {
            UgseTheme {
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                ) {
                    UgseApp()
                }
            }
        }
    }
}
