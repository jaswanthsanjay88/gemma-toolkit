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
import javax.inject.Inject
import javax.inject.Singleton

data class ClassNotesState(
    val isRecording: Boolean = false,
    val isTranscribing: Boolean = false,
    val isSummarizing: Boolean = false,
    val elapsedSeconds: Long = 0L,
    val chunksRecorded: Int = 0,
    val chunksTranscribed: Int = 0,
    val transcript: String = "",
    val summary: String = "",
    val statusMessage: String = "",
    val lastSessionDir: String? = null
)

@Singleton
class ClassNotesSession @Inject constructor() {
    private val _state = MutableStateFlow(ClassNotesState())
    val state: StateFlow<ClassNotesState> = _state.asStateFlow()

    fun update(transform: (ClassNotesState) -> ClassNotesState) {
        _state.update(transform)
    }

    fun setTranscript(text: String) {
        _state.update { it.copy(transcript = text) }
    }

    fun setSummary(text: String) {
        _state.update { it.copy(summary = text) }
    }

    fun reset() {
        _state.value = ClassNotesState()
    }
}

@AndroidEntryPoint
class ClassNotesRecordingService : Service() {

    @Inject
    lateinit var sharedEngine: LiteRtEngine

    @Inject
    lateinit var session: ClassNotesSession

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recordingJob: Job? = null
    private var transcriptionJob: Job? = null
    private var chunkChannel: Channel<File>? = null
    @Volatile
    private var shouldRecord = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecordingAndSummarize()
                return START_NOT_STICKY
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
        val notification = buildNotification(elapsedSeconds = 0L, isSummarizing = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val sessionDir = File(filesDir, "class_notes/${System.currentTimeMillis()}").apply { mkdirs() }
        val channel = Channel<File>(capacity = Channel.UNLIMITED)
        chunkChannel = channel
        shouldRecord = true

        session.update {
            ClassNotesState(
                isRecording = true,
                isTranscribing = false,
                isSummarizing = false,
                elapsedSeconds = 0L,
                chunksRecorded = 0,
                chunksTranscribed = 0,
                transcript = "",
                summary = "",
                statusMessage = "Recording locally on this phone…",
                lastSessionDir = sessionDir.absolutePath
            )
        }

        // Background consumer feeds completed <= 25s WAV chunks sequentially into shared Gemma engine.
        transcriptionJob = serviceScope.launch {
            for (wavFile in channel) {
                session.update { it.copy(isTranscribing = true) }
                val chunkIdx = wavFile.nameWithoutExtension
                val res = sharedEngine.transcribeAudioChunk(
                    wavFile = wavFile,
                    onStatus = { status ->
                        session.update { it.copy(statusMessage = status) }
                    }
                )
                res.onSuccess { text ->
                    Log.i(TAG, "Transcribed $chunkIdx chars=${text.length}")
                    session.update { cur ->
                        val merged = if (text.isBlank()) cur.transcript
                        else if (cur.transcript.isBlank()) text
                        else "${cur.transcript} $text"
                        cur.copy(
                            transcript = merged,
                            chunksTranscribed = cur.chunksTranscribed + 1,
                            statusMessage = if (cur.isRecording) "Recording locally · chunk ${cur.chunksTranscribed + 1} transcribed" else "Transcribing remaining audio…"
                        )
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Chunk $chunkIdx failed: ${err.message}")
                    session.update { cur ->
                        cur.copy(
                            chunksTranscribed = cur.chunksTranscribed + 1,
                            statusMessage = "Audio transcription note: ${err.message ?: "could not decode chunk"}"
                        )
                    }
                }
            }
            session.update { it.copy(isTranscribing = false) }
            runSummaryAndStopSelf()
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
                        isRecording = false,
                        statusMessage = "Microphone could not start. Check permission."
                    )
                }
                channel.close()
                return@launch
            }

            val pcmBuffer = ByteArray(4096)
            val maxBytesPerChunk = SAMPLE_RATE * BYTES_PER_SAMPLE * CHUNK_DURATION_SECONDS
            var chunkStream = ByteArrayOutputStream()
            var chunkCount = 0
            var totalBytesRecorded = 0L
            var lastNotifSec = -1L

            try {
                recorder.startRecording()
                while (isActive && shouldRecord) {
                    val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                    if (read > 0) {
                        chunkStream.write(pcmBuffer, 0, read)
                        totalBytesRecorded += read

                        val elapsedSec = totalBytesRecorded / (SAMPLE_RATE * BYTES_PER_SAMPLE)
                        if (elapsedSec != lastNotifSec) {
                            lastNotifSec = elapsedSec
                            session.update { it.copy(elapsedSeconds = elapsedSec) }
                            updateNotification(buildNotification(elapsedSec, isSummarizing = false))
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
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }

            // Flush final partial chunk (at least 1 second so encoder has valid speech frame)
            if (chunkStream.size() >= SAMPLE_RATE * BYTES_PER_SAMPLE) {
                chunkCount++
                val wav = File(sessionDir, "chunk_${"%04d".format(chunkCount)}.wav")
                writeWav(wav, chunkStream.toByteArray(), SAMPLE_RATE)
                session.update { it.copy(chunksRecorded = chunkCount) }
                channel.trySend(wav)
            }
            channel.close()
        }
    }

    private fun stopRecordingAndSummarize() {
        shouldRecord = false
        session.update {
            it.copy(
                isRecording = false,
                statusMessage = "Finishing transcription…"
            )
        }
        updateNotification(buildNotification(session.state.value.elapsedSeconds, isSummarizing = true))
    }

    private suspend fun runSummaryAndStopSelf() {
        val transcript = session.state.value.transcript.trim()
        if (transcript.isNotEmpty()) {
            session.update { it.copy(isSummarizing = true, statusMessage = "Cleaning up and summarizing…") }
            val result = sharedEngine.generateText(
                systemPrompt = SUMMARY_SYSTEM_PROMPT,
                userPrompt = "Clean fillers, fix punctuation without changing meaning, and summarize this class transcript into Key points, Definitions, and Homework:\n\n$transcript",
                maxOutputTokens = 768,
                temperature = 0.15
            )
            result.onSuccess { summary ->
                session.update {
                    it.copy(
                        summary = summary,
                        isSummarizing = false,
                        statusMessage = "Notes ready."
                    )
                }
            }.onFailure { err ->
                session.update {
                    it.copy(
                        isSummarizing = false,
                        statusMessage = "Summary unavailable: ${err.message}"
                    )
                }
            }
        } else {
            session.update {
                it.copy(
                    isSummarizing = false,
                    statusMessage = it.statusMessage.ifBlank { "No speech transcribed." }
                )
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        shouldRecord = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(elapsedSeconds: Long, isSummarizing: Boolean): Notification {
        val stopIntent = Intent(this, ClassNotesRecordingService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val mm = elapsedSeconds / 60
        val ss = elapsedSeconds % 60
        val title = if (isSummarizing) "Summarizing class notes…" else "Recording class notes"
        val body = if (isSummarizing) "Processing locally on device" else "Elapsed %02d:%02d · audio stays on phone".format(mm, ss)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (!isSummarizing) {
                    addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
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

        const val ACTION_START = "com.gemmatoolkit.classnotes.START"
        const val ACTION_STOP = "com.gemmatoolkit.classnotes.STOP"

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
            val intent = Intent(context, ClassNotesRecordingService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ClassNotesRecordingService::class.java).apply {
                action = ACTION_STOP
            }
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
                putShort(1) // PCM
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
