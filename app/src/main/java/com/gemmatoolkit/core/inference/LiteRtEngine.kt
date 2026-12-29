package com.gemmatoolkit.core.inference

import android.content.Context
import android.util.Log
import com.gemmatoolkit.core.model.DeviceCapability
import com.gemmatoolkit.core.model.ModelSpec
import com.gemmatoolkit.core.model.ToolkitPrefs
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single shared LiteRT-LM engine instance for the entire Gemma ToolKit app.
 * No mini app loads its own model.
 */
@Singleton
class LiteRtEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: ToolkitPrefs
) {
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedModelPath: String? = null
    private var activeSpec: ModelSpec? = null

    private val _activeBackend = MutableStateFlow<String?>(null)
    val activeBackend: StateFlow<String?> = _activeBackend.asStateFlow()

    private val _activeModelLabel = MutableStateFlow("Not loaded")
    val activeModelLabel: StateFlow<String> = _activeModelLabel.asStateFlow()

    val isInitialized: Boolean
        get() = engine?.isInitialized() == true

    fun currentSpec(): ModelSpec? {
        val report = DeviceCapability.inspect(context)
        return prefs.resolveActiveModel(report)
    }

    fun currentModelFile(): File? {
        val spec = currentSpec() ?: return null
        return prefs.modelFile(spec).takeIf { prefs.isModelVerifiedReady(spec) }
    }

    /**
     * Ensures the shared Engine is initialized for the given [spec] and [modelFile].
     * Tries the previously saved working backend first; otherwise probes GPU then falls back to CPU,
     * persisting whichever backend initializes cleanly.
     */
    suspend fun ensureInitialized(
        spec: ModelSpec,
        modelFile: File,
        onStatus: (String) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (engine?.isInitialized() == true && loadedModelPath == modelFile.absolutePath) {
                return@withLock Result.success(Unit)
            }
            closeLocked()

            val cacheDir = File(context.cacheDir, "litertlm_cache").apply { mkdirs() }.absolutePath
            val savedBackend = prefs.getSavedBackend(spec)

            val orderedAttempts = when (savedBackend) {
                BACKEND_CPU -> listOf(BACKEND_CPU)
                BACKEND_GPU -> listOf(BACKEND_GPU, BACKEND_CPU)
                else -> listOf(BACKEND_GPU, BACKEND_CPU)
            }

            var lastError: Throwable? = null
            for (backendName in orderedAttempts) {
                try {
                    onStatus("Loading ${spec.displayName} ($backendName)…")
                    val backend = if (backendName == BACKEND_GPU) Backend.GPU() else Backend.CPU()
                    val visionBackend = if (backendName == BACKEND_GPU) Backend.GPU() else Backend.CPU()
                    val config = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = backend,
                        visionBackend = visionBackend,
                        maxNumTokens = 2048,
                        maxNumImages = 1,
                        cacheDir = cacheDir
                    )
                    val candidate = Engine(config)
                    candidate.initialize()
                    engine = candidate
                    loadedModelPath = modelFile.absolutePath
                    activeSpec = spec
                    _activeBackend.value = backendName
                    _activeModelLabel.value = "${spec.displayName} · $backendName"
                    prefs.setSavedBackend(spec, backendName)
                    Log.i(TAG, "Initialized ${spec.displayName} on $backendName")
                    return@withLock Result.success(Unit)
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to init ${spec.displayName} on $backendName", t)
                    lastError = t
                    if (backendName == savedBackend) {
                        prefs.clearSavedBackend(spec)
                    }
                }
            }
            Result.failure(lastError ?: IllegalStateException("Could not initialize ${spec.displayName}."))
        }
    }

    /**
     * Runs a serialized conversation against the shared engine.
     * Used by RedPen (via its exact ConversationConfig), See, and Form helper.
     */
    suspend fun <T> withEngine(
        spec: ModelSpec? = currentSpec(),
        modelFile: File? = spec?.let { prefs.modelFile(it) },
        onStatus: (String) -> Unit = {},
        block: suspend (Engine) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        val targetSpec = spec ?: return@withContext Result.failure(
            IllegalStateException("No compatible model selected for this device.")
        )
        val targetFile = modelFile ?: return@withContext Result.failure(
            IllegalStateException("Model file not found. Download ${targetSpec.displayName} first.")
        )
        if (!targetFile.exists()) {
            return@withContext Result.failure(
                IllegalStateException("${targetSpec.displayName} is not downloaded yet.")
            )
        }

        val init = ensureInitialized(targetSpec, targetFile, onStatus)
        if (init.isFailure) {
            return@withContext Result.failure(
                init.exceptionOrNull() ?: IllegalStateException("Model failed to load.")
            )
        }

        mutex.withLock {
            val active = engine ?: return@withLock Result.failure(
                IllegalStateException("Engine is not initialized.")
            )
            runCatching { block(active) }
        }
    }

    /** Convenience helper for multimodal image + text streaming (See & Form helper). */
    suspend fun generateWithImage(
        systemPrompt: String,
        userPrompt: String,
        imageFile: File,
        maxOutputTokens: Int = 512,
        temperature: Double = 0.2,
        onStatus: (String) -> Unit = {},
        onStreamChunk: (String) -> Unit = {}
    ): Result<String> {
        return withEngine(onStatus = onStatus) { active ->
            onStatus("Thinking…")
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(systemPrompt),
                samplerConfig = SamplerConfig(
                    topK = 24,
                    topP = 0.9,
                    temperature = temperature,
                    seed = 42
                ),
                maxOutputToken = maxOutputTokens,
                thinkingConfig = ThinkingConfig(enableThinking = false)
            )
            val output = StringBuilder()
            active.createConversation(convConfig).use { conversation ->
                val msg = Contents.of(
                    Content.ImageFile(imageFile.absolutePath),
                    Content.Text(userPrompt)
                )
                conversation.sendMessageAsync(msg).collect { chunkMsg ->
                    val chunk = chunkMsg.contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                    if (chunk.isNotEmpty()) {
                        output.append(chunk)
                        onStreamChunk(output.toString())
                    }
                }
            }
            output.toString().trim()
        }
    }

    fun close() {
        closeLocked()
    }

    private fun closeLocked() {
        runCatching { engine?.close() }
        engine = null
        loadedModelPath = null
        activeSpec = null
        _activeBackend.value = null
        _activeModelLabel.value = "Not loaded"
    }

    companion object {
        private const val TAG = "LiteRtEngine"
        const val BACKEND_GPU = "GPU"
        const val BACKEND_CPU = "CPU"
    }
}
