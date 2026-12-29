package com.gemmatoolkit.tools.classnotes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.gemmatoolkit.core.inference.LiteRtEngine
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import javax.inject.Inject
import javax.inject.Singleton

enum class ClassNotesPhase {
    Idle, Recording, Processing, Result
}

data class ClassNotesState(
    val phase: ClassNotesPhase = ClassNotesPhase.Idle,
    val isPaused: Boolean = false,
    val isStopping: Boolean = false,
    val elapsedSeconds: Long = 0L,
    val chunksRecorded: Int = 0,
    val chunksTranscribed: Int = 0,
    val totalChunksExpected: Int = 0,
    val transcript: String = "",
    val summary: String = "",
    val statusMessage: String = "",
    val activeNoteId: String? = null,
    val title: String = "",
    val audioDirPath: String = "",
    val quizJson: String = "",
    val waveform: List<Float> = emptyList()
)

@Singleton
class ClassNotesSession @Inject constructor(
    private val repository: ClassNotesRepository
) {
    private val _state = MutableStateFlow(ClassNotesState())
    val state: StateFlow<ClassNotesState> = _state.asStateFlow()

    val savedNotes: StateFlow<List<SavedClassNote>> = repository.notes

    fun update(transform: (ClassNotesState) -> ClassNotesState) {
        _state.update(transform)
    }

    fun openSavedNote(note: SavedClassNote) {
        _state.value = ClassNotesState(
            phase = ClassNotesPhase.Result,
            elapsedSeconds = note.durationSeconds,
            transcript = note.transcript,
            summary = note.summary,
            title = note.title,
            audioDirPath = note.audioDirPath,
            quizJson = note.quizJson,
            activeNoteId = note.id,
            statusMessage = ""
        )
    }

    fun setTranscript(text: String) {
        _state.update { it.copy(transcript = text) }
        val id = _state.value.activeNoteId ?: return
        repository.updateTranscript(id, text)
    }

    fun setSummary(text: String) {
        _state.update { it.copy(summary = text) }
        val id = _state.value.activeNoteId ?: return
        repository.updateSummary(id, text)
    }

    fun setQuizJson(json: String) {
        _state.update { it.copy(quizJson = json) }
        val id = _state.value.activeNoteId ?: return
        repository.updateQuizJson(id, json)
    }

    fun renameNote(id: String, newTitle: String) {
        repository.rename(id, newTitle)
        if (_state.value.activeNoteId == id) {
            _state.update { it.copy(title = newTitle) }
        }
    }

    fun deleteSavedNote(id: String) {
        repository.delete(id)
        if (_state.value.activeNoteId == id) {
            _state.value = ClassNotesState()
        }
    }

    fun backToIdle() {
        if (_state.value.phase == ClassNotesPhase.Recording || _state.value.phase == ClassNotesPhase.Processing) return
        _state.value = ClassNotesState()
    }
}

@AndroidEntryPoint
class ClassNotesRecordingService : Service() {

    @Inject
    lateinit var sharedEngine: LiteRtEngine

    @Inject
    lateinit var session: ClassNotesSession

    @Inject
    lateinit var repository: ClassNotesRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recordingJob: Job? = null
    private var transcriptionJob: Job? = null
    private var chunkChannel: Channel<File>? = null
    @Volatile
    private var shouldRecord = false
    @Volatile
    private var isPaused = false
    @Volatile
    private var peakRmsSeen = 0.0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecordingAndSummarize()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                if (shouldRecord) {
                    isPaused = !isPaused
                    session.update {
                        it.copy(
                            isPaused = isPaused,
                            statusMessage = if (isPaused) "Paused" else "Recording on this phone"
                        )
                    }
                    updateNotification(buildNotification(session.state.value.elapsedSeconds, isPaused, isProcessing = false))
                }
                return START_STICKY
            }
            ACTION_START -> {
                if (!shouldRecord) {
                    startForegroundRecording()
                }
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startForegroundRecording() {
        ensureNotificationChannel()
        val notification = buildNotification(elapsedSeconds = 0L, paused = false, isProcessing = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val sessionId = System.currentTimeMillis().toString()
        val sessionDir = File(filesDir, "class_notes/$sessionId").apply { mkdirs() }
        val channel = Channel<File>(capacity = Channel.UNLIMITED)
        chunkChannel = channel
        shouldRecord = true
        isPaused = false
        peakRmsSeen = 0.0

        session.update {
            ClassNotesState(
                phase = ClassNotesPhase.Recording,
                isPaused = false,
                isStopping = false,
                elapsedSeconds = 0L,
                chunksRecorded = 0,
                chunksTranscribed = 0,
                totalChunksExpected = 0,
                transcript = "",
                summary = "",
                statusMessage = "Recording on this phone",
                activeNoteId = sessionId,
                audioDirPath = sessionDir.absolutePath,
                waveform = List(WAVEFORM_BARS) { 0.08f }
            )
        }

        // Background consumer feeds completed <= 25s WAV chunks sequentially into shared Gemma engine.
        transcriptionJob = serviceScope.launch {
            for (wavFile in channel) {
                val res = sharedEngine.transcribeAudioChunk(
                    wavFile = wavFile,
                    onStatus = { status ->
                        session.update { cur ->
                            if (cur.phase == ClassNotesPhase.Processing) cur.copy(statusMessage = status)
                            else cur
                        }
                    }
                )
                res.onSuccess { text ->
                    Log.i(TAG, "Transcribed ${wavFile.nameWithoutExtension} chars=${text.length}")
                    session.update { cur ->
                        val clean = text.trim()
                        val merged = when {
                            clean.isBlank() -> cur.transcript
                            cur.transcript.isBlank() -> clean
                            else -> "${cur.transcript} $clean"
                        }
                        cur.copy(
                            transcript = merged,
                            chunksTranscribed = cur.chunksTranscribed + 1
                        )
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Chunk ${wavFile.nameWithoutExtension} failed: ${err.message}")
                    session.update { cur ->
                        cur.copy(
                            chunksTranscribed = cur.chunksTranscribed + 1,
                            statusMessage = err.message ?: "Could not decode audio chunk."
                        )
                    }
                }
            }
            runSummaryAndStopSelf(sessionId)
        }

        // Producer captures 16kHz mono 16-bit PCM directly into 25-second WAV chunks.
        recordingJob = serviceScope.launch {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(SAMPLE_RATE)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord failed to initialize")
                shouldRecord = false
                session.update {
                    it.copy(
                        phase = ClassNotesPhase.Idle,
                        isStopping = false,
                        statusMessage = "Microphone could not start. Check permission."
                    )
                }
                channel.close()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            val pcmBuffer = ByteArray(4096)
            val maxBytesPerChunk = SAMPLE_RATE * BYTES_PER_SAMPLE * CHUNK_DURATION_SECONDS
            var chunkStream = ByteArrayOutputStream()
            var chunkCount = 0
            var totalBytesRecorded = 0L
            var lastNotifSec = -1L
            var lastWaveMs = 0L

            try {
                recorder.startRecording()
                while (isActive && shouldRecord) {
                    val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                    if (read <= 0) continue

                    if (isPaused) {
                        val now = System.currentTimeMillis()
                        if (now - lastWaveMs >= 100L) {
                            lastWaveMs = now
                            session.update { cur ->
                                cur.copy(waveform = (cur.waveform.drop(1) + 0.05f))
                            }
                        }
                        continue
                    }

                    chunkStream.write(pcmBuffer, 0, read)
                    totalBytesRecorded += read

                    // Compute real RMS mic level for live waveform + silence detection
                    val rms = computeRmsNormalized(pcmBuffer, read)
                    if (rms > peakRmsSeen) peakRmsSeen = rms

                    val now = System.currentTimeMillis()
                    if (now - lastWaveMs >= 75L) {
                        lastWaveMs = now
                        val level = (rms * 3.6).toFloat().coerceIn(0.06f, 1.0f)
                        session.update { cur ->
                            val next = if (cur.waveform.size >= WAVEFORM_BARS) {
                                cur.waveform.drop(1) + level
                            } else {
                                cur.waveform + level
                            }
                            cur.copy(waveform = next)
                        }
                    }

                    val elapsedSec = totalBytesRecorded / (SAMPLE_RATE * BYTES_PER_SAMPLE)
                    if (elapsedSec != lastNotifSec) {
                        lastNotifSec = elapsedSec
                        session.update { it.copy(elapsedSeconds = elapsedSec) }
                        updateNotification(buildNotification(elapsedSec, paused = false, isProcessing = false))
                    }

                    if (chunkStream.size() >= maxBytesPerChunk) {
                        chunkCount++
                        val wav = File(sessionDir, "chunk_${"%04d".format(chunkCount)}.wav")
                        writeWav(wav, chunkStream.toByteArray(), SAMPLE_RATE)
                        chunkStream = ByteArrayOutputStream()
                        session.update { it.copy(chunksRecorded = chunkCount) }
                        channel.trySend(wav)
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }

            // Flush final partial chunk if at least 1 second and not silent
            val minFinalBytes = SAMPLE_RATE * BYTES_PER_SAMPLE // 1 second
            if (chunkStream.size() >= minFinalBytes && peakRmsSeen >= SILENCE_RMS_THRESHOLD) {
                chunkCount++
                val wav = File(sessionDir, "chunk_${"%04d".format(chunkCount)}.wav")
                writeWav(wav, chunkStream.toByteArray(), SAMPLE_RATE)
                session.update { it.copy(chunksRecorded = chunkCount) }
                channel.trySend(wav)
            }

            session.update { cur ->
                cur.copy(
                    totalChunksExpected = chunkCount,
                    phase = if (chunkCount == 0) ClassNotesPhase.Result else ClassNotesPhase.Processing
                )
            }
            channel.close()
        }
    }

    private fun stopRecordingAndSummarize() {
        shouldRecord = false
        isPaused = false
        session.update {
            it.copy(
                phase = ClassNotesPhase.Processing,
                isPaused = false,
                isStopping = true,
                statusMessage = "Finishing…"
            )
        }
        updateNotification(buildNotification(session.state.value.elapsedSeconds, paused = false, isProcessing = true))
    }

    private suspend fun runSummaryAndStopSelf(sessionId: String) {
        val cur = session.state.value
        val tooShort = cur.elapsedSeconds < 2L
        val silent = peakRmsSeen < SILENCE_RMS_THRESHOLD
        val transcript = cur.transcript.trim()

        if (tooShort || silent || transcript.isBlank()) {
            val msg = if (tooShort || silent) {
                "Nothing was heard. Try speaking closer to the microphone."
            } else {
                "No speech could be transcribed from this recording."
            }
            session.update {
                it.copy(
                    phase = ClassNotesPhase.Idle,
                    isStopping = false,
                    isPaused = false,
                    transcript = "",
                    summary = "",
                    statusMessage = msg
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        session.update {
            it.copy(
                phase = ClassNotesPhase.Processing,
                statusMessage = "Summarizing notes…"
            )
        }
        val result = sharedEngine.generateText(
            systemPrompt = SUMMARY_SYSTEM_PROMPT,
            userPrompt = "Clean fillers, fix punctuation without changing meaning, and summarize this class transcript into Key points, Definitions, and Homework:\n\n$transcript",
            maxOutputTokens = 768,
            temperature = 0.15
        )
        val summaryText = result.getOrDefault("").trim()
        val rawTitle = sharedEngine.generateText(
            systemPrompt = "Generate a concise 3 to 6 word title for this class note. Output ONLY the title, no quotes or punctuation.",
            userPrompt = transcript.take(600),
            maxOutputTokens = 24,
            temperature = 0.1
        ).getOrDefault("")
        val finalTitle = QuizParser.extractTitleWords(rawTitle, transcript)

        val finalNote = SavedClassNote(
            id = sessionId,
            title = finalTitle,
            createdAtMs = sessionId.toLongOrNull() ?: System.currentTimeMillis(),
            durationSeconds = cur.elapsedSeconds,
            audioDirPath = cur.audioDirPath,
            transcript = transcript,
            summary = summaryText,
            quizJson = ""
        )
        repository.save(finalNote)
        session.update {
            it.copy(
                phase = ClassNotesPhase.Result,
                isStopping = false,
                title = finalTitle,
                summary = summaryText,
                transcript = transcript,
                activeNoteId = sessionId,
                statusMessage = if (summaryText.isNotBlank()) "Notes saved." else "Transcript saved (summary unavailable)."
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        shouldRecord = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun computeRmsNormalized(buffer: ByteArray, length: Int): Double {
        var sumSq = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val lo = buffer[i].toInt() and 0xFF
            val hi = buffer[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            count++
            i += 2
        }
        return if (count == 0) 0.0 else sqrt(sumSq / count)
    }

    private fun buildNotification(elapsedSeconds: Long, paused: Boolean, isProcessing: Boolean): Notification {
        val stopIntent = Intent(this, ClassNotesRecordingService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = Intent(this, ClassNotesRecordingService::class.java).apply { action = ACTION_TOGGLE_PAUSE }
        val pausePending = PendingIntent.getService(
            this, 2, pauseIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val mm = elapsedSeconds / 60
        val ss = elapsedSeconds % 60
        val title = when {
            isProcessing -> "Processing class notes…"
            paused -> "Recording paused"
            else -> "Recording class notes"
        }
        val body = if (isProcessing) "Working locally on device"
        else "%02d:%02d · audio stays on phone".format(mm, ss)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (!isProcessing) {
                    addAction(
                        if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                        if (paused) "Resume" else "Pause",
                        pausePending
                    )
                    addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
                }
            }
            .build()
    }

    private fun updateNotification(notification: Notification) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Class notes recording",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Keeps microphone recording active while screen is off"
                    }
                )
            }
        }
    }

    companion object {
        private const val TAG = "ClassNotesService"
        private const val CHANNEL_ID = "class_notes_channel"
        private const val NOTIFICATION_ID = 2001

        const val SAMPLE_RATE = 16_000
        const val BYTES_PER_SAMPLE = 2
        const val CHUNK_DURATION_SECONDS = 25 // <= 30s per requirement
        const val WAVEFORM_BARS = 32
        private const val SILENCE_RMS_THRESHOLD = 0.006

        const val ACTION_START = "com.gemmatoolkit.classnotes.START"
        const val ACTION_STOP = "com.gemmatoolkit.classnotes.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.gemmatoolkit.classnotes.TOGGLE_PAUSE"

        private val SUMMARY_SYSTEM_PROMPT = """
            You clean up and summarize classroom lecture transcripts accurately.
            Rules:
            - Remove filler words (um, uh, like, you know) and fix punctuation WITHOUT changing the speaker's meaning.
            - Do NOT invent facts, dates, or homework not present in the transcript.
            - Output plain text with these three exact headings:
              Key points
              - ...
              Definitions
              - ... (or "None mentioned.")
              Homework
              - ... (or "None mentioned.")
        """.trimIndent()

        fun start(context: Context) {
            val intent = Intent(context, ClassNotesRecordingService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun togglePause(context: Context) {
            val intent = Intent(context, ClassNotesRecordingService::class.java).apply { action = ACTION_TOGGLE_PAUSE }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ClassNotesRecordingService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }

        fun writeWav(file: File, pcmData: ByteArray, sampleRate: Int) {
            val channels = 1
            val bitsPerSample = 16
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val dataSize = pcmData.size
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(36 + dataSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1)
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort((channels * bitsPerSample / 8).toShort())
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataSize)
            }.array()
            FileOutputStream(file).use { out ->
                out.write(header)
                out.write(pcmData)
            }
        }
    }
}
