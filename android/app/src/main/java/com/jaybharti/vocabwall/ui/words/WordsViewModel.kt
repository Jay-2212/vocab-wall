package com.jaybharti.vocabwall.ui.words

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jaybharti.vocabwall.appGraph
import com.jaybharti.vocabwall.data.WordEntity
import com.jaybharti.vocabwall.data.isTip
import com.jaybharti.vocabwall.ui.isKnownLocally
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class WordFilter { All, Learning, Known }

/** Which list the Words screen shows: vocabulary words or study tips. */
enum class WordKind { Words, Tips }

data class WordsUiState(
    val loaded: Boolean = false,
    val items: List<WordEntity> = emptyList(),
    val allCount: Int = 0,
    val learningCount: Int = 0,
    val knownCount: Int = 0,
    /** Totals per kind, for the Words / Tips switch (ignoring search and filter). */
    val wordsTotal: Int = 0,
    val tipsTotal: Int = 0,
)

class WordsViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.appGraph

    /** Search text kept as Compose state so the TextField never lags behind typing. */
    var query by mutableStateOf("")
        private set

    private val filter = MutableStateFlow(WordFilter.All)
    val currentFilter: StateFlow<WordFilter> = filter

    private val kind = MutableStateFlow(WordKind.Words)
    val currentKind: StateFlow<WordKind> = kind

    private val words = graph.repository.observeAll()
        .map<List<WordEntity>, List<WordEntity>?> { it }
        .catch { emit(emptyList()) }

    val state: StateFlow<WordsUiState> = combine(
        words,
        snapshotFlow { query.trim() },
        filter,
        kind,
    ) { all, q, f, k ->
        if (all == null) return@combine WordsUiState()
        val ofKind = all.filter { it.isTip == (k == WordKind.Tips) }
        val sorted = ofKind.sortedWith(
            compareByDescending<WordEntity> { it.addedAt }.thenBy { it.word.lowercase() },
        )
        val known = sorted.count { it.isKnownLocally }
        val matching = if (q.isEmpty()) sorted else sorted.filter { it.matches(q) }
        val items = when (f) {
            WordFilter.All -> matching
            WordFilter.Learning -> matching.filter { !it.isKnownLocally }
            WordFilter.Known -> matching.filter { it.isKnownLocally }
        }
        WordsUiState(
            loaded = true,
            items = items,
            allCount = sorted.size,
            learningCount = sorted.size - known,
            knownCount = known,
            wordsTotal = all.count { !it.isTip },
            tipsTotal = all.count { it.isTip },
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WordsUiState())

    fun onQueryChange(value: String) {
        query = value
    }

    fun setFilter(value: WordFilter) {
        filter.value = value
    }

    fun setKind(value: WordKind) {
        kind.value = value
    }

    fun toggleKnown(word: WordEntity) {
        val target = !word.isKnownLocally
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { graph.repository.setKnown(word.id, target) }
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
                // Local update failed (rare); the list simply keeps its previous state.
            }
        }
    }

    private fun WordEntity.matches(q: String): Boolean =
        word.contains(q, ignoreCase = true) ||
            definition.contains(q, ignoreCase = true) ||
            (partOfSpeech?.contains(q, ignoreCase = true) ?: false)
}
