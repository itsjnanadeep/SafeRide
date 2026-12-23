package com.example.saferide.service

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.saferide.data.model.SpeechEngineStatus
import com.example.saferide.data.model.SpeechRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Speech synthesis abstraction allowing unit tests to inject a deterministic fake engine
 * while production code drives Android's native offline [TextToSpeech].
 */
interface SpeechEngine {
    val status: StateFlow<SpeechEngineStatus>

    fun initialize()

    fun speak(
        request: SpeechRequest,
        onDone: (utteranceId: String) -> Unit,
        onError: (utteranceId: String) -> Unit
    ): Boolean

    fun stopAndClear()

    fun shutdown()
}

/**
 * Safe wrapper around Android's native offline [TextToSpeech] engine.
 * Holds only the application context to avoid Activity or Service leaks.
 */
class AndroidTextToSpeechEngine(
    context: Context,
    private val volume: Float = DEFAULT_ALERT_VOLUME
) : SpeechEngine {

    private val appContext: Context = context.applicationContext
    private var textToSpeech: TextToSpeech? = null
    private val utteranceCallbacks = ConcurrentHashMap<String, Pair<(String) -> Unit, (String) -> Unit>>()

    private val _status = MutableStateFlow(SpeechEngineStatus.UNINITIALIZED)
    override val status: StateFlow<SpeechEngineStatus> = _status.asStateFlow()

    @Synchronized
    override fun initialize() {
        if (_status.value == SpeechEngineStatus.INITIALIZING ||
            _status.value == SpeechEngineStatus.READY
        ) {
            return
        }

        _status.value = SpeechEngineStatus.INITIALIZING
        try {
            lateinit var engineInstance: TextToSpeech
            engineInstance = TextToSpeech(appContext) { initStatus ->
                handleInitCallback(engineInstance, initStatus)
            }
            textToSpeech = engineInstance
        } catch (_: Exception) {
            textToSpeech = null
            _status.value = SpeechEngineStatus.FAILED
        }
    }

    @Synchronized
    private fun handleInitCallback(engine: TextToSpeech, initStatus: Int) {
        if (textToSpeech !== engine) {
            // Engine was already shut down before async init finished.
            runCatching { engine.shutdown() }
            return
        }

        if (initStatus != TextToSpeech.SUCCESS) {
            _status.value = SpeechEngineStatus.FAILED
            return
        }

        val defaultLocaleResult = runCatching { engine.setLanguage(Locale.getDefault()) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        val finalLocaleResult = if (
            defaultLocaleResult == TextToSpeech.LANG_MISSING_DATA ||
            defaultLocaleResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            runCatching { engine.setLanguage(Locale.US) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        } else {
            defaultLocaleResult
        }

        if (finalLocaleResult == TextToSpeech.LANG_MISSING_DATA ||
            finalLocaleResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            _status.value = SpeechEngineStatus.FAILED
            return
        }

        runCatching {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        val id = utteranceId ?: return
                        utteranceCallbacks.remove(id)?.first?.invoke(id)
                    }

                    @Deprecated("Deprecated in API 21")
                    override fun onError(utteranceId: String?) {
                        val id = utteranceId ?: return
                        utteranceCallbacks.remove(id)?.second?.invoke(id)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        val id = utteranceId ?: return
                        utteranceCallbacks.remove(id)?.second?.invoke(id)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        val id = utteranceId ?: return
                        utteranceCallbacks.remove(id)
                    }
                }
            )
        }

        _status.value = SpeechEngineStatus.READY
    }

    @Synchronized
    override fun speak(
        request: SpeechRequest,
        onDone: (utteranceId: String) -> Unit,
        onError: (utteranceId: String) -> Unit
    ): Boolean {
        val engine = textToSpeech
        if (_status.value != SpeechEngineStatus.READY || engine == null) {
            return false
        }

        utteranceCallbacks[request.utteranceId] = onDone to onError
        return try {
            engine.setSpeechRate(request.speechRate.coerceIn(0.75f, 1.5f))
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0.0f, 1.0f))
            }
            // QUEUE_FLUSH keeps native queue free of stale OS backlog because SafeRide manages
            // strict one-at-a-time queuing and staleness checks before each dispatch.
            val result = engine.speak(
                request.text,
                TextToSpeech.QUEUE_FLUSH,
                params,
                request.utteranceId
            )
            if (result != TextToSpeech.SUCCESS) {
                utteranceCallbacks.remove(request.utteranceId)
                false
            } else {
                true
            }
        } catch (_: Exception) {
            utteranceCallbacks.remove(request.utteranceId)
            false
        }
    }

    @Synchronized
    override fun stopAndClear() {
        utteranceCallbacks.clear()
        runCatching { textToSpeech?.stop() }
    }

    @Synchronized
    override fun shutdown() {
        utteranceCallbacks.clear()
        val engine = textToSpeech
        textToSpeech = null
        _status.value = SpeechEngineStatus.UNINITIALIZED
        if (engine != null) {
            runCatching {
                engine.setOnUtteranceProgressListener(null)
                engine.stop()
                engine.shutdown()
            }
        }
    }

    companion object {
        const val DEFAULT_ALERT_VOLUME = 1.0f
    }
}
