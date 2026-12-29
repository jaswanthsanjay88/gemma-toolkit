package com.gemmatoolkit

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.gemmatoolkit.core.cloud.ApiKeyStore
import com.gemmatoolkit.core.cloud.GemmaCloudClient
import com.gemmatoolkit.core.download.ModelDownloadController
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.input.HardwareKeyBus
import com.gemmatoolkit.core.input.LocalHardwareKeyBus
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.gemmatoolkit.core.speech.SpeechService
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

    @Inject
    lateinit var sharedEngine: LiteRtEngine

    @Inject
    lateinit var apiKeyStore: ApiKeyStore

    @Inject
    lateinit var cloudClient: GemmaCloudClient

    @Inject
    lateinit var speechService: SpeechService

    private val keyBus = HardwareKeyBus()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            CompositionLocalProvider(LocalHardwareKeyBus provides keyBus) {
                ToolkitShell(
                    toolRegistry = toolRegistry,
                    prefs = prefs,
                    downloadController = downloadController,
                    sharedEngine = sharedEngine,
                    apiKeyStore = apiKeyStore,
                    cloudClient = cloudClient,
                    speechService = speechService,
                    startOnHome = startOnHome
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && keyBus.onVolumeDown()) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
