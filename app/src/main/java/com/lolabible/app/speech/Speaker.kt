package com.lolabible.app.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Reads text aloud with the phone's built-in text-to-speech engine (works offline once the
 * voice is installed). The engine is only started the first time something is spoken.
 *
 * Reading can be paused and continued. The engine itself cannot pause, so pausing stops it and
 * remembers the line and the word it had reached; continuing reads the rest from that word
 * (or from the start of that line, with engines that do not report words).
 *
 * Call [shutdown] when the owner is destroyed to release the engine.
 */
class Speaker(context: Context) {

    enum class Event { VoiceUnavailable }

    enum class Status { Idle, Speaking, Paused }

    /** What is happening now. [line] is the index of the line being read, or paused on. */
    data class Playback(val status: Status = Status.Idle, val line: Int = 0)

    private class Session(val lines: List<String>, val locales: List<Locale>)

    private val appContext = context.applicationContext
    private var engine: TextToSpeech? = null
    private var engineReady = false

    /** True when reading should begin as soon as the engine has finished starting. */
    private var startWhenReady = false

    private var session: Session? = null
    private var batchCounter = 0

    // The fields below are shared with the engine's callback thread, guarded by [lock].
    private val lock = Any()

    /** Utterance id prefix of the lines now queued in the engine; null when nothing should play. */
    private var activePrefix: String? = null
    private var lastLine = 0

    /** The queued batch began at this line, skipping its first [batchFirstOffset] characters. */
    private var batchFirstLine = 0
    private var batchFirstOffset = 0

    /** Characters of the current line that have already been read. */
    private var offsetInLine = 0

    private val _playback = MutableStateFlow(Playback())
    val playback: StateFlow<Playback> = _playback.asStateFlow()

    private val _events = MutableSharedFlow<Event>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<Event> = _events.asSharedFlow()

    /** Reads [lines] in order from line [startAt], replacing anything currently being read. */
    fun speak(lines: List<String>, locales: List<Locale>, startAt: Int = 0) {
        silence()
        if (lines.isEmpty()) {
            fail()
            return
        }
        session = Session(lines, locales)
        play(line = startAt.coerceIn(lines.indices), offset = 0)
    }

    /** Stops the voice but remembers the place, so [resume] can continue from it. */
    fun pause() {
        if (_playback.value.status != Status.Speaking) return
        silence()
        _playback.value = _playback.value.copy(status = Status.Paused)
    }

    /** Continues after [pause]. */
    fun resume() {
        val paused = _playback.value
        if (paused.status != Status.Paused || session == null) return
        play(line = paused.line, offset = synchronized(lock) { offsetInLine })
    }

    /** Stops reading and forgets the place. */
    fun stop() {
        silence()
        session = null
        _playback.value = Playback()
    }

    fun shutdown() {
        stop()
        engine?.shutdown()
        engine = null
        engineReady = false
    }

    /** Stops the voice. Progress callbacks that are still on their way are ignored. */
    private fun silence() {
        startWhenReady = false
        synchronized(lock) { activePrefix = null }
        engine?.stop()
    }

    private fun play(line: Int, offset: Int) {
        synchronized(lock) { offsetInLine = offset }
        _playback.value = Playback(Status.Speaking, line)
        val current = engine
        when {
            current == null -> {
                startWhenReady = true
                engine = TextToSpeech(appContext, ::onEngineInit)
            }
            !engineReady -> startWhenReady = true
            else -> enqueue(current)
        }
    }

    private fun onEngineInit(status: Int) {
        val current = engine ?: return
        val start = startWhenReady
        startWhenReady = false
        if (status != TextToSpeech.SUCCESS) {
            current.shutdown()
            engine = null
            if (start) fail()
            return
        }
        engineReady = true
        current.setOnUtteranceProgressListener(progressListener)
        if (start) enqueue(current)
    }

    /** Hands the engine everything from the current place to the end. */
    private fun enqueue(engine: TextToSpeech) {
        val session = session ?: return
        val locale = session.locales.firstOrNull { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
        if (locale == null || engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
            fail()
            return
        }
        val firstLine = _playback.value.line
        val prefix = "r${++batchCounter}-"
        val firstOffset = synchronized(lock) {
            offsetInLine = offsetInLine.coerceIn(0, session.lines[firstLine].length)
            activePrefix = prefix
            lastLine = session.lines.lastIndex
            batchFirstLine = firstLine
            batchFirstOffset = offsetInLine
            offsetInLine
        }
        for (index in firstLine..session.lines.lastIndex) {
            val text = if (index == firstLine) session.lines[index].substring(firstOffset) else session.lines[index]
            engine.speak(text, TextToSpeech.QUEUE_ADD, null, prefix + index)
        }
    }

    private fun fail() {
        silence()
        session = null
        _playback.value = Playback()
        _events.tryEmit(Event.VoiceUnavailable)
    }

    // Called on a background thread by the engine.
    private val progressListener = object : UtteranceProgressListener() {

        /** The line an utterance belongs to, or null if it is not part of what should be playing. */
        private fun lineOf(utteranceId: String?): Int? {
            val prefix = activePrefix ?: return null
            if (utteranceId == null || !utteranceId.startsWith(prefix)) return null
            return utteranceId.substring(prefix.length).toIntOrNull()
        }

        private fun offsetAtStartOf(line: Int) = if (line == batchFirstLine) batchFirstOffset else 0

        override fun onStart(utteranceId: String?) = synchronized(lock) {
            val line = lineOf(utteranceId) ?: return
            offsetInLine = offsetAtStartOf(line)
            _playback.value = Playback(Status.Speaking, line)
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) = synchronized(lock) {
            val line = lineOf(utteranceId) ?: return
            offsetInLine = offsetAtStartOf(line) + start
        }

        override fun onDone(utteranceId: String?) = synchronized(lock) {
            val line = lineOf(utteranceId) ?: return
            if (line == lastLine) {
                activePrefix = null
                _playback.value = Playback()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = onError(utteranceId, TextToSpeech.ERROR)

        // The engine gave up part-way (it drops everything queued after an error). Keep the
        // place instead of losing it, so reading can be continued from the same word.
        override fun onError(utteranceId: String?, errorCode: Int) = synchronized(lock) {
            val line = lineOf(utteranceId) ?: return
            activePrefix = null
            _playback.value = Playback(Status.Paused, line)
        }
    }
}
