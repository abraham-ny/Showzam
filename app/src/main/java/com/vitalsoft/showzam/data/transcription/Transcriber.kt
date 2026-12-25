package com.vitalsoft.showzam.data.transcription

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.vitalsoft.showzam.core.Utterance

interface TranscriptionProvider {
    fun start(language: String, events: Events)
    fun stop()

    interface Events {
        fun partial(text: String)
        fun utterance(u: Utterance)
        fun level(value: Float)
        fun finished()
        fun failed(message: String)
    }
}

/**
 * Android SpeechRecognizer. Call only from the main thread.
 * With [audio] set (16 kHz mono PCM, API 33+) it reads that stream instead of the microphone.
 */
class AndroidTranscriber(private val context: Context, private val audio: ParcelFileDescriptor? = null) : TranscriptionProvider {
    private var recognizer: SpeechRecognizer? = null
    private var stopped = false
    private var onDevice = false
    private var errors = 0

    val usesOnDevice: Boolean get() = onDevice

    override fun start(language: String, events: TranscriptionProvider.Events) {
        onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        if (!onDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
            events.failed("Speech recognition is not available on this device. Type a line instead.")
            return
        }
        create(language, events)
    }

    private fun create(language: String, events: TranscriptionProvider.Events) {
        recognizer?.destroy()
        val r = if (onDevice && Build.VERSION.SDK_INT >= 31) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        if (Build.VERSION.SDK_INT >= 33) {
            if (audio != null) {
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                    .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            }
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) = events.level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                text(partialResults)?.let { events.partial(it.text) }
            }

            override fun onSegmentResults(segmentResults: Bundle) {
                text(segmentResults)?.let(events::utterance)
            }

            override fun onEndOfSegmentedSession() = events.finished()

            override fun onResults(results: Bundle?) {
                errors = 0
                text(results)?.let(events::utterance)
                if (audio != null || stopped) events.finished() else r.startListening(intent)
            }

            override fun onError(error: Int) {
                val silence = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                when {
                    stopped || (audio != null && silence) -> events.finished()
                    error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        events.failed("Microphone permission is needed to listen.")
                    silence && audio == null -> r.startListening(intent)
                    // 12 and 13: the on-device model lacks this language.
                    onDevice && (error == 12 || error == 13) && SpeechRecognizer.isRecognitionAvailable(context) -> {
                        onDevice = false
                        create(language, events)
                    }
                    ++errors <= 2 && audio == null -> create(language, events)
                    else -> events.failed(
                        if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) {
                            "Speech recognition needs a connection on this device."
                        } else "Speech recognition stopped (code $error). Try again.",
                    )
                }
            }
        })
        r.startListening(intent)
    }

    private fun text(b: Bundle?): Utterance? {
        val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: return null
        val confidence = b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()?.takeIf { it > 0 }
        return Utterance(text, confidence = confidence)
    }

    override fun stop() {
        stopped = true
        recognizer?.stopListening()
    }

    fun release() {
        stopped = true
        recognizer?.destroy()
        recognizer = null
    }
}
