package com.jaybharti.vocabwall.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.appGraph
import com.jaybharti.vocabwall.data.Settings
import com.jaybharti.vocabwall.data.WordEntity
import com.jaybharti.vocabwall.data.isTip
import com.jaybharti.vocabwall.rotation.Coverage
import com.jaybharti.vocabwall.rotation.CoverageMath
import com.jaybharti.vocabwall.sync.SyncScheduler
import com.jaybharti.vocabwall.ui.ConnectionForm
import com.jaybharti.vocabwall.ui.SetWallpaper
import com.jaybharti.vocabwall.ui.isKnownLocally
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Home preview shows (a word or a tip). `totalCount` counts words only. [loaded] is false until Room has emitted once. */
data class PreviewState(
    val loaded: Boolean = false,
    val word: WordEntity? = null,
    val activeCount: Int = 0,
    val totalCount: Int = 0,
)

/** One-off message for the snackbar. [undoKnownId] offers an Undo for "marked known". */
data class UiMessage(val text: String, val undoKnownId: Long? = null)

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application = application
    private val graph = application.appGraph

    val settings: StateFlow<Settings> = graph.settings.settings

    private val words: StateFlow<List<WordEntity>?> = graph.repository.observeAll()
        .map<List<WordEntity>, List<WordEntity>?> { it }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val syncing: StateFlow<Boolean> = SyncScheduler.observeSyncNow(application)
        .catch { emit(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Word the user tapped to in the preview while Vocab Wall is not the active wallpaper. */
    private val previewOverrideId = MutableStateFlow<Long?>(null)

    val preview: StateFlow<PreviewState> = combine(settings, words, previewOverrideId) { s, all, overrideId ->
        if (all == null) return@combine PreviewState()
        val active = all.filter { !it.isKnownLocally }
        val shown = overrideId?.let { id -> active.firstOrNull { it.id == id } }
            ?: s.currentWordId?.let { id -> active.firstOrNull { it.id == id } }
            ?: active.firstOrNull { !it.isTip }
            ?: active.firstOrNull()
        PreviewState(loaded = true, word = shown, activeCount = active.size, totalCount = all.count { !it.isTip })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreviewState())

    /** Coverage of the active pool from the impression log; refreshed on every log write and every minute. */
    val coverage: StateFlow<Coverage?> = combine(words, graph.exposure.changes(), minuteTicker()) { all, _, _ -> all }
        .map { all ->
            if (all == null) return@map null
            val activeIds = all.filter { !it.isKnownLocally }.map { it.id }
            val now = System.currentTimeMillis()
            CoverageMath.compute(activeIds, graph.exposure.log(now), now)
        }
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val connection = ConnectionForm(graph, viewModelScope, application.applicationContext)

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<UiMessage> = _messages.asSharedFlow()

    fun setIntervalMinutes(minutes: Int) = graph.settings.setIntervalMinutes(minutes)

    fun setFontScale(scale: Float) = graph.settings.setFontScale(scale)

    fun setTipsEvery(everyN: Int) = graph.settings.setTipsEvery(everyN)

    /**
     * Tap on the preview. If Vocab Wall is the live wallpaper, ask the engine to rotate (the preview follows
     * `currentWordId`). Otherwise step through active words locally, without touching rotation state.
     */
    fun onPreviewTap() {
        if (SetWallpaper.isActive(app)) {
            previewOverrideId.value = null
            graph.settings.requestRotate()
            return
        }
        val all = words.value ?: return
        val active = all.filter { !it.isKnownLocally }
        if (active.size < 2) return
        val currentId = preview.value.word?.id
        val index = active.indexOfFirst { it.id == currentId }
        previewOverrideId.value = active[(index + 1).mod(active.size)].id
    }

    fun syncNow() {
        if (!settings.value.isConfigured) {
            _messages.tryEmit(UiMessage(app.getString(R.string.ui_connect_first)))
            return
        }
        SyncScheduler.syncNow(app)
    }

    /** Marks the word shown in the preview (the current wallpaper word) as known, then asks the engine to rotate. */
    fun markCurrentKnown() {
        val word = preview.value.word ?: return
        viewModelScope.launch {
            val ok = setKnownSafely(word.id, true)
            previewOverrideId.value = null
            // The engine already replaces a known word when Room reports it; only rotate if it is still showing.
            graph.settings.requestRotate(awayFromId = word.id)
            if (ok) _messages.emit(UiMessage(app.getString(R.string.ui_marked_known, word.word), undoKnownId = word.id))
        }
    }

    fun undoKnown(id: Long) {
        viewModelScope.launch { setKnownSafely(id, false) }
    }

    fun saveConnection() {
        viewModelScope.launch {
            if (connection.saveIfValid() && settings.value.isConfigured) {
                _messages.emit(UiMessage(app.getString(R.string.ui_connection_saved)))
            }
        }
    }

    private suspend fun setKnownSafely(id: Long, known: Boolean): Boolean = try {
        withContext(Dispatchers.IO) { graph.repository.setKnown(id, known) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
}

private fun minuteTicker(): Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(60_000L)
    }
}
