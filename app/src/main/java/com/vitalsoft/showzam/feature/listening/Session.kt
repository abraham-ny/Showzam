package com.vitalsoft.showzam.feature.listening

import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.vitalsoft.showzam.AppContainer
import com.vitalsoft.showzam.core.*
import com.vitalsoft.showzam.core.database.Discovery
import com.vitalsoft.showzam.core.workers.Workers
import com.vitalsoft.showzam.data.metadata.Metadata
import com.vitalsoft.showzam.data.quietly
import com.vitalsoft.showzam.data.transcription.AndroidTranscriber
import com.vitalsoft.showzam.data.transcription.PcmExtractor
import com.vitalsoft.showzam.data.transcription.TranscriptionProvider
import com.vitalsoft.showzam.feature.widgets.Widgets
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File

enum class Stage { IDLE, LISTENING, TRANSCRIBING, SEARCHING, REVIEW, FOUND }

data class SessionState(
    val stage: Stage = Stage.IDLE,
    val startedAt: Long = 0,
    val level: Float = 0f,
    val partial: String = "",
    val utterances: List<Utterance> = emptyList(),
    val transcript: String = "",
    val message: String = "",
    val onDevice: Boolean = false,
)

data class Result(
    val candidates: List<Candidate>,
    val selected: Candidate,
    val metadata: Metadata? = null,
    val loading: Boolean = true,
    val transcript: String = "",
)

/** The single identification state machine, shared by the service and the UI. Main thread only. */
class Session(private val app: AppContainer) {
    private val mutable = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = mutable
    private val resultState = MutableStateFlow<Result?>(null)
    val result: StateFlow<Result?> = resultState

    private var transcriber: AndroidTranscriber? = null
    private var job: Job? = null
    private var metadataJob: Job? = null
    private var onStopService: () -> Unit = {}

    val busy get() = state.value.stage in setOf(Stage.LISTENING, Stage.TRANSCRIBING, Stage.SEARCHING)

    fun startListening(onStop: () -> Unit) {
        if (busy) return
        onStopService = onStop
        mutable.value = SessionState(Stage.LISTENING, startedAt = SystemClock.elapsedRealtime())
        job = app.scope.launch {
            app.sessions.startSession()
            val t = AndroidTranscriber(app.context)
            transcriber = t
            t.start(app.settings.value.language, events)
            mutable.update { it.copy(onDevice = t.usesOnDevice) }
            delay(45_000)
            finishListening()
        }
    }

    fun finishListening() {
        if (state.value.stage != Stage.LISTENING) return
        job?.cancel()
        mutable.update { it.copy(stage = Stage.TRANSCRIBING) }
        transcriber?.stop()
        // Some recognisers never deliver a final callback.
        job = app.scope.launch {
            delay(3_000)
            complete()
        }
    }

    fun importFile(uri: Uri) {
        if (busy) return
        if (Build.VERSION.SDK_INT < 33) {
            review("", "Transcribing files needs Android 13 or newer. You can type a line you heard below.")
            return
        }
        mutable.value = SessionState(Stage.TRANSCRIBING, message = "Reading audio…")
        job = app.scope.launch {
            val pcm = File(app.context.cacheDir, "import.pcm")
            var descriptor: ParcelFileDescriptor? = null
            try {
                app.sessions.startSession()
                withContext(Dispatchers.IO) { PcmExtractor.extract(app.context, uri, pcm) { !isActive } }
                descriptor = ParcelFileDescriptor.open(pcm, ParcelFileDescriptor.MODE_READ_ONLY)
                val t = AndroidTranscriber(app.context, descriptor)
                transcriber = t
                mutable.update { it.copy(message = "Transcribing…") }
                t.start(app.settings.value.language, events)
                mutable.update { it.copy(onDevice = t.usesOnDevice) }
                delay(240_000)
                complete()
                awaitCancellation()
            } catch (e: IllegalArgumentException) {
                review("", e.message ?: "That file could not be read.")
            } catch (e: java.io.IOException) {
                review("", "That file could not be read.")
            } finally {
                withContext(NonCancellable) {
                    runCatching { descriptor?.close() }
                    pcm.delete()
                }
            }
        }
    }

    private val events = object : TranscriptionProvider.Events {
        override fun partial(text: String) = mutable.update { it.copy(partial = text) }
        override fun level(value: Float) = mutable.update { it.copy(level = value) }
        override fun utterance(u: Utterance) {
            mutable.update { it.copy(utterances = it.utterances + u, partial = "") }
            // Enough dialogue for a good lookup.
            if (state.value.utterances.size >= 6) finishListening()
        }

        override fun finished() {
            complete()
        }

        override fun failed(message: String) {
            val heard = state.value.utterances
            if (heard.isEmpty()) {
                release()
                review("", message)
                job?.cancel()
            } else complete()
        }
    }

    private fun release() {
        transcriber?.release()
        transcriber = null
        onStopService()
        onStopService = {}
    }

    private fun complete() {
        val s = state.value
        if (s.stage != Stage.LISTENING && s.stage != Stage.TRANSCRIBING) return
        val heard = s.utterances + listOfNotNull(s.partial.takeIf { it.isNotBlank() }?.let { Utterance(it) })
        release()
        job?.cancel()
        val lines = Transcript.lines(heard)
        if (lines.isEmpty()) review("", "No dialogue was heard. Turn the volume up or move closer and try again.")
        else search(lines, lines.joinToString("\n"))
    }

    /** Searches typed or edited text. A new session is counted only for freshly typed input. */
    fun searchText(text: String, countSession: Boolean) {
        if (busy) return
        val lines = Transcript.lines(text.lines().map { Utterance(it) })
        if (lines.isEmpty()) review(text, "Enter at least one line of dialogue.")
        else {
            mutable.value = SessionState(Stage.SEARCHING, transcript = text)
            app.scope.launch {
                if (countSession) app.sessions.startSession()
                search(lines, text)
            }
        }
    }

    private fun search(lines: List<String>, transcript: String) {
        mutable.value = SessionState(Stage.SEARCHING, transcript = transcript)
        job = app.scope.launch {
            val outcome = app.orchestrator.identify(lines)
            val best = outcome.candidates.firstOrNull()
            if (best == null) {
                review(transcript, explain(outcome.failure))
                quietly { app.telemetry.record("identify_failed", mapOf("reason" to (outcome.failure?.name ?: "UNKNOWN"))) }
                return@launch
            }
            resultState.value = Result(outcome.candidates, best, transcript = transcript)
            mutable.value = SessionState(Stage.FOUND, transcript = transcript)
            loadMetadata(best, record = true)
            quietly { app.telemetry.record("identified", mapOf("provider" to best.providers.joinToString("+"))) }
        }
    }

    fun select(candidate: Candidate) {
        val current = resultState.value ?: return
        resultState.value = current.copy(selected = candidate, metadata = null, loading = true)
        loadMetadata(candidate, record = false)
    }

    /** Opens a saved discovery again without counting a new one. */
    fun open(c: Candidate) {
        resultState.value = Result(listOf(c), c)
        loadMetadata(c, record = false)
    }

    private fun loadMetadata(c: Candidate, record: Boolean) {
        metadataJob?.cancel()
        metadataJob = app.scope.launch {
            var metadata: Metadata? = null
            try {
                quietly { metadata = withTimeoutOrNull(20_000) { app.tmdb.lookup(c) } }
                resultState.update { if (it?.selected?.key == c.key) it.copy(metadata = metadata, loading = false) else it }
            } finally {
                if (record) withContext(NonCancellable) { quietly { save(c, metadata) } }
            }
        }
    }

    private suspend fun save(c: Candidate, m: Metadata?) {
        app.db.history().insert(
            Discovery(
                productionKey = c.key, imdbId = c.imdbId, tmdbId = m?.tmdbId ?: c.tmdbId, type = c.type.name,
                season = c.season, episode = c.episode, title = m?.title ?: c.title, year = m?.year ?: c.year,
                genres = m?.genres?.joinToString(",").orEmpty(), posterPath = m?.poster,
                discoveredAt = System.currentTimeMillis(), provider = c.providers.joinToString("+"),
                score = c.score, country = app.settings.value.country,
            ),
        )
        Widgets.refresh(app.context)
        Workers.scheduleReminder(app.context)
    }

    /** Shows candidates the user gathered from the in-app Yarn page. */
    fun showCandidates(candidates: List<Candidate>, transcript: String) {
        if (busy) return
        val ranked = Ranker.rank(candidates)
        val best = ranked.firstOrNull() ?: return
        resultState.value = Result(ranked, best, transcript = transcript)
        mutable.value = SessionState(Stage.FOUND, transcript = transcript)
        loadMetadata(best, record = true)
    }

    fun editTranscript(text: String) {
        if (!busy) review(text, "Edit the lines and search again.")
    }

    fun cancel() {
        job?.cancel()
        release()
        mutable.value = SessionState()
    }

    fun acknowledge() {
        if (state.value.stage == Stage.FOUND) mutable.value = SessionState()
    }

    private fun review(transcript: String, message: String) {
        mutable.value = SessionState(Stage.REVIEW, transcript = transcript, message = message)
    }

    private fun explain(kind: FailureKind?) = when (kind) {
        FailureKind.NO_MATCH -> "No convincing match. Record a longer sample with more distinctive dialogue."
        FailureKind.RATE_LIMITED -> "The service is busy. Wait a minute and retry."
        FailureKind.QUOTA_EXHAUSTED -> "Today's lookup allowance is used up. Try again tomorrow or add your own key in Settings."
        FailureKind.TIMEOUT -> "The search took too long. Check your connection and retry."
        FailureKind.UNAVAILABLE -> "Couldn't reach the identification service. Check your connection and retry."
        FailureKind.CONFIGURATION -> "Identification is not set up yet. Add a Wyzie key in Settings."
        FailureKind.INVALID_REQUEST -> "Those lines couldn't be searched. Try longer lines."
        else -> "The identification service had a problem. Please retry."
    }
}
