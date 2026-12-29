package com.gemmatoolkit

import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gemmatoolkit.core.download.ModelDownloadController
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.tool.ToolRegistry
import com.gemmatoolkit.ui.ToolkitShell
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var toolRegistry: ToolRegistry

    @Inject
    lateinit var prefs: ToolkitPrefs

    @Inject
    lateinit var downloadController: ModelDownloadController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Always light status/navigation bar icons to match the light-by-default theme
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val startOnHome = isDebuggable && intent.getBooleanExtra("preview_home", false)

        setContent {
            ToolkitShell(
                toolRegistry = toolRegistry,
                prefs = prefs,
                downloadController = downloadController,
                startOnHome = startOnHome
            )
        }
    }
}
