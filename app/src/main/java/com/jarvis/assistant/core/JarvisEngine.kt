package com.jarvis.assistant.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.jarvis.assistant.service.JarvisService
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns speech recognition, text-to-speech and the command queue.
 * The foreground service calls start()/stop(); the activity can submit typed commands.
 */
object JarvisEngine {

    private enum class Mode { WAKE, COMMAND }

    private lateinit var appContext: Context
    private lateinit var prefs: Prefs
    private lateinit var processor: CommandProcessor

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val commandMutex = Mutex()

    private var initialized = false
    private var running = false
    private var listening = false
    private var processing = false
    private var speaking = false
    private var suppressCallbacks = false
    private var lastListenStartAt = 0L
    private var pendingCommands = 0
    private var mode = Mode.WAKE

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val ttsReadySignal = CompletableDeferred<Boolean>()
    private var speechDone: CompletableDeferred<Unit>? = null

    private val wakeRegex = Regex(
        "\\b(?:(?:hey|ok|okay|yo)[\\s,]+)?(?:jarvis|jervis|jarvas|javis)\\b",
        RegexOption.IGNORE_CASE
    )

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        appContext = context.applicationContext
        prefs = Prefs(appContext)
        processor = CommandProcessor(appContext)
        initTts()
        AssistantBus.state.value = AssistantBus.State.OFF
        AssistantBus.status.value = "Offline — tap the mic to start"
        if (AssistantBus.messages.value.isEmpty()) {
            AssistantBus.addJarvis(greeting())
        }
    }

    fun start() {
        if (!initialized) return
        if (running) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            AssistantBus.state.value = AssistantBus.State.OFF
            AssistantBus.status.value = "Microphone permission is needed"
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            AssistantBus.state.value = AssistantBus.State.OFF
            AssistantBus.status.value = "No speech recognition service is available. Typed commands still work."
            return
        }
        running = true
        AssistantBus.serviceRunning.value = true
        processing = false
        speaking = false
        startWake(0)
    }

    fun stop() {
        running = false
        pendingCommands = 0
        processing = false
        speaking = false
        listening = false
        suppressCallbacks = true
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        runCatching { tts?.stop() }
        speechDone?.complete(Unit)
        speechDone = null
        AssistantBus.micLevel.value = 0f
        AssistantBus.state.value = AssistantBus.State.OFF
        AssistantBus.status.value = "Offline — tap the mic to start"
        AssistantBus.serviceRunning.value = false
    }

    /** Commands typed in the UI still work even when the listening service is off. */
    fun submit(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || !initialized) return
        enqueue(cleaned)
    }

    fun updateSpeechRate() {
        if (initialized) runCatching { tts?.setSpeechRate(prefs.speechRate) }
    }

    // ---------------------------------------------------------------------
    // Speech recognition
    // ---------------------------------------------------------------------

    private fun ensureRecognizer(): SpeechRecognizer? {
        recognizer?.let { return it }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) return null
        val onDevice = if (Build.VERSION.SDK_INT >= 31 &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
        ) {
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) }.getOrNull()
        } else {
            null
        }
        val created = onDevice ?: runCatching {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }.getOrNull() ?: return null
        created.setRecognitionListener(listener)
        recognizer = created
        return created
    }

    private fun wakeIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 15000L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 15000L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2500L)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
    }

    private fun commandIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 700L)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
    }

    private fun startWake(delayMs: Long = 0) {
        if (!running || processing || speaking) return
        handler.removeCallbacks(wakeRunnable)
        handler.postDelayed(wakeRunnable, delayMs)
    }

    private val wakeRunnable = Runnable {
        if (!running || processing || speaking) return@Runnable
        mode = Mode.WAKE
        listening = false
        suppressCallbacks = true
        AssistantBus.state.value = AssistantBus.State.LISTENING
        AssistantBus.status.value = "Say “Hey Jarvis”"
        AssistantBus.micLevel.value = 0f

        runCatching { recognizer?.cancel() }
        handler.postDelayed({
            if (!running || processing || speaking) {
                suppressCallbacks = false
                return@postDelayed
            }
            val rec = ensureRecognizer()
            if (rec == null) {
                suppressCallbacks = false
                AssistantBus.status.value = "Speech recognition isn't available"
                return@postDelayed
            }
            suppressCallbacks = false
            val started = runCatching { rec.startListening(wakeIntent()) }.isSuccess
            listening = started
            lastListenStartAt = SystemClock.elapsedRealtime()
            if (started) startWatchdog(22000L) else startWake(1200L)
        }, 260L)
    }

    private fun startCommandCapture() {
        if (!running || processing || speaking) {
            suppressCallbacks = false
            return
        }
        mode = Mode.COMMAND
        listening = false
        suppressCallbacks = true
        AssistantBus.state.value = AssistantBus.State.AWAKE
        AssistantBus.status.value = "Listening… say your command"
        AssistantBus.micLevel.value = 0f

        runCatching { recognizer?.cancel() }
        handler.postDelayed({
            if (!running || processing || speaking || mode != Mode.COMMAND) {
                suppressCallbacks = false
                return@postDelayed
            }
            val rec = ensureRecognizer()
            if (rec == null) {
                suppressCallbacks = false
                mode = Mode.WAKE
                startWake(900L)
                return@postDelayed
            }
            suppressCallbacks = false
            val started = runCatching { rec.startListening(commandIntent()) }.isSuccess
            listening = started
            lastListenStartAt = SystemClock.elapsedRealtime()
            if (started) {
                startWatchdog(12000L)
            } else {
                mode = Mode.WAKE
                startWake(900L)
            }
        }, 320L)
    }

    private val watchdog = Runnable {
        if (running && !processing && !speaking) startWake(0)
    }

    private fun startWatchdog(ms: Long) {
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, ms)
    }

    private fun resetWatchdog() {
        if (running && !processing && !speaking) {
            startWatchdog(if (mode == Mode.WAKE) 22000L else 12000L)
        }
    }

    private fun acknowledge() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 130)
            handler.postDelayed({ runCatching { tone.release() } }, 420L)
        }
        runCatching {
            val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            vibrator?.vibrate(VibrationEffect.createOneShot(28L, 80))
        }
    }

    private fun onWakeDetected(afterWake: String) {
        if (!running || processing || speaking) return
        listening = false
        suppressCallbacks = true
        runCatching { recognizer?.cancel() }
        acknowledge()
        if (afterWake.isNotBlank()) {
            suppressCallbacks = false
            enqueue(afterWake)
        } else {
            handler.postDelayed({ startCommandCapture() }, 180L)
        }
    }

    private fun commandFromWake(text: String): String? {
        val match = wakeRegex.find(text) ?: return null
        return text.substring(match.range.last + 1)
            .trim()
            .trimStart(',', '.', '!', '?', ' ')
            .trim()
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (suppressCallbacks || !running) return
            listening = true
            AssistantBus.micLevel.value = 0f
        }

        override fun onBeginningOfSpeech() {
            if (suppressCallbacks) return
            resetWatchdog()
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (suppressCallbacks) return
            AssistantBus.micLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (suppressCallbacks) return
            listening = false
            AssistantBus.micLevel.value = 0f
            if (speaking || processing) return

            // A cancel() from our own transition can deliver ERROR_CLIENT late.
            if (error == SpeechRecognizer.ERROR_CLIENT &&
                SystemClock.elapsedRealtime() - lastListenStartAt < 1500L
            ) {
                return
            }

            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    AssistantBus.status.value = "Microphone permission was revoked"
                    stop()
                    JarvisService.stop(appContext)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> startWake(1400L)
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> startWake(1800L)
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_CLIENT -> {
                    if (mode == Mode.COMMAND) {
                        mode = Mode.WAKE
                        AssistantBus.status.value = "Say “Hey Jarvis”"
                    }
                    startWake(350L)
                }
                else -> startWake(800L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (suppressCallbacks || processing || speaking) return
            resetWatchdog()
            if (mode != Mode.WAKE) return
            val text = bestResult(partialResults) ?: return
            val after = commandFromWake(text) ?: return
            onWakeDetected(after)
        }

        override fun onResults(results: Bundle?) {
            if (suppressCallbacks) return
            listening = false
            AssistantBus.micLevel.value = 0f
            if (processing || speaking) return
            val text = bestResult(results)

            when (mode) {
                Mode.WAKE -> {
                    if (text == null) {
                        startWake(200L)
                        return
                    }
                    val after = commandFromWake(text)
                    if (after == null) startWake(120L) else onWakeDetected(after)
                }
                Mode.COMMAND -> {
                    if (text.isNullOrBlank()) {
                        mode = Mode.WAKE
                        AssistantBus.status.value = "Say “Hey Jarvis”"
                        startWake(400L)
                    } else {
                        enqueue(text)
                    }
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun bestResult(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    // ---------------------------------------------------------------------
    // Commands
    // ---------------------------------------------------------------------

    private fun enqueue(text: String) {
        pendingCommands++
        processing = true
        mode = Mode.WAKE
        listening = false
        AssistantBus.addUser(text)
        AssistantBus.state.value = AssistantBus.State.THINKING
        AssistantBus.status.value = "Thinking…"

        scope.launch {
            var shutdown = false
            commandMutex.withLock {
                AssistantBus.state.value = AssistantBus.State.THINKING
                AssistantBus.status.value = "Thinking…"
                val result = runCatching { processor.process(text) }.getOrElse { error ->
                    CommandResult(
                        "Something went wrong in my circuits, ${address()}. " +
                            (error.message ?: "Unknown error")
                    )
                }
                AssistantBus.addJarvis(result.reply)
                speak(result.spoken)
                shutdown = result.shutdown
            }

            pendingCommands = (pendingCommands - 1).coerceAtLeast(0)
            if (pendingCommands > 0) return@launch

            processing = false
            if (shutdown) {
                stopAndService()
                return@launch
            }
            if (running) {
                AssistantBus.state.value = AssistantBus.State.LISTENING
                AssistantBus.status.value = "Say “Hey Jarvis”"
                startWake(250L)
            } else {
                AssistantBus.state.value = AssistantBus.State.OFF
                AssistantBus.status.value = "Offline — tap the mic to start"
            }
        }
    }

    private suspend fun speak(text: String) {
        if (!prefs.speechEnabled || text.isBlank()) return
        val ready = ttsReady || withTimeoutOrNull(2500L) { ttsReadySignal.await() } == true
        if (!ready) return
        val engine = tts ?: return

        speaking = true
        suppressCallbacks = true
        listening = false
        AssistantBus.state.value = AssistantBus.State.SPEAKING
        AssistantBus.status.value = "Speaking"
        AssistantBus.micLevel.value = 0f
        runCatching { recognizer?.cancel() }
        handler.postDelayed({ suppressCallbacks = false }, 350L)

        val done = CompletableDeferred<Unit>()
        speechDone = done
        runCatching { engine.setSpeechRate(prefs.speechRate) }
        val utteranceId = UUID.randomUUID().toString()
        val queued = runCatching {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (queued == TextToSpeech.ERROR) done.complete(Unit)

        val timeout = (text.length * 90L + 4500L).coerceIn(6000L, 45000L)
        withTimeoutOrNull(timeout) { done.await() }
        speechDone = null
        speaking = false
        AssistantBus.micLevel.value = 0f
    }

    private fun stopAndService() {
        stop()
        JarvisService.stop(appContext)
    }

    private fun initTts() {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                var result = runCatching { tts?.setLanguage(Locale.US) }.getOrNull()
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    result = runCatching { tts?.setLanguage(Locale.getDefault()) }.getOrNull()
                }
                ttsReady = result != null &&
                    result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                runCatching { tts?.setSpeechRate(prefs.speechRate) }
                runCatching {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) = completeSpeech()

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) = completeSpeech()

                        override fun onError(utteranceId: String?, errorCode: Int) = completeSpeech()
                    })
                }
            }
            ttsReadySignal.complete(ttsReady)
        }
    }

    private fun completeSpeech() {
        handler.post { speechDone?.complete(Unit) }
    }

    private fun greeting(): String {
        val hour = java.time.LocalTime.now().hour
        val part = when {
            hour < 12 -> "morning"
            hour < 17 -> "afternoon"
            else -> "evening"
        }
        val name = prefs.userName.ifBlank { "sir" }
        return "Good $part, $name. I am J.A.R.V.I.S. Say “Hey Jarvis” or type a command."
    }

    private fun address(): String = prefs.userName.ifBlank { "sir" }
}
