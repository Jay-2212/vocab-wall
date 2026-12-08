package com.jaybharti.vocabwall.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jaybharti.vocabwall.AppGraph
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.data.AuthException
import com.jaybharti.vocabwall.data.VocabApi
import com.jaybharti.vocabwall.sync.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Result of "Test connection". Never carries the token. */
sealed interface TestStatus {
    data object Idle : TestStatus
    data object Running : TestStatus
    data class Ok(val count: Int) : TestStatus
    data object InvalidUrl : TestStatus
    data object MissingToken : TestStatus
    data object Unauthorized : TestStatus
    data object Network : TestStatus
}

fun TestStatus.message(context: Context): String? = when (this) {
    TestStatus.Idle -> null
    TestStatus.Running -> context.getString(R.string.ui_testing)
    is TestStatus.Ok ->
        if (count <= 0) context.getString(R.string.ui_test_ok_empty)
        else context.resources.getQuantityString(R.plurals.ui_test_ok, count, count)
    TestStatus.InvalidUrl -> context.getString(R.string.ui_test_invalid_url)
    TestStatus.MissingToken -> context.getString(R.string.ui_test_missing_token)
    TestStatus.Unauthorized -> context.getString(R.string.ui_test_unauthorized)
    TestStatus.Network -> context.getString(R.string.ui_test_network)
}

val TestStatus.isError: Boolean
    get() = this is TestStatus.InvalidUrl || this is TestStatus.MissingToken ||
        this is TestStatus.Unauthorized || this is TestStatus.Network

/**
 * Compose-observable state for the Worker URL + token form, shared by onboarding and Home.
 * The token lives only in memory here and in EncryptedSharedPreferences via [SettingsStore]; it is never logged.
 */
class ConnectionForm(
    private val graph: AppGraph,
    private val scope: CoroutineScope,
    private val appContext: Context,
) {
    var url by mutableStateOf(graph.settings.current().workerUrl)
        private set
    var token by mutableStateOf(graph.settings.current().token)
        private set
    var tokenVisible by mutableStateOf(false)
        private set
    var status by mutableStateOf<TestStatus>(TestStatus.Idle)
        private set

    private var testJob: Job? = null

    /** True when the fields differ from what is saved. */
    val isDirty: Boolean
        get() {
            val saved = graph.settings.current()
            val normalized = VocabApi.normalizeBaseUrl(url) ?: url.trim()
            return normalized != saved.workerUrl || token.trim() != saved.token
        }

    val hasInput: Boolean get() = url.isNotBlank() || token.isNotBlank()

    fun onUrlChange(value: String) {
        url = value
        resetStatus()
    }

    fun onTokenChange(value: String) {
        token = value
        resetStatus()
    }

    fun toggleTokenVisible() {
        tokenVisible = !tokenVisible
    }

    /** Re-reads saved values (e.g. after returning to the screen). */
    fun reloadFromSettings() {
        val s = graph.settings.current()
        url = s.workerUrl
        token = s.token
        resetStatus()
    }

    private fun resetStatus() {
        testJob?.cancel()
        testJob = null
        status = TestStatus.Idle
    }

    /** Validates locally; returns the normalized URL or sets an error status and returns null. */
    private fun validate(): String? {
        val normalized = VocabApi.normalizeBaseUrl(url)
        if (normalized == null) {
            status = TestStatus.InvalidUrl
            return null
        }
        if (token.isBlank()) {
            status = TestStatus.MissingToken
            return null
        }
        return normalized
    }

    /** Calls GET /api/words?limit=1 with the typed (unsaved) credentials. */
    fun test() {
        val normalized = validate() ?: return
        val typedToken = token.trim()
        testJob?.cancel()
        status = TestStatus.Running
        testJob = scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { graph.api.testConnection(normalized, typedToken) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            status = result.fold(
                onSuccess = { TestStatus.Ok(it) },
                onFailure = { if (it is AuthException) TestStatus.Unauthorized else TestStatus.Network },
            )
        }
    }

    /**
     * Saves the connection if valid and starts a sync. Returns true when saved (or nothing needed saving).
     * Blank fields are treated as "not now" and return true without saving.
     */
    suspend fun saveIfValid(): Boolean {
        if (url.isBlank() && token.isBlank()) return true
        val normalized = validate() ?: return false
        val trimmedToken = token.trim()
        withContext(Dispatchers.IO) { graph.settings.setConnection(normalized, trimmedToken) }
        url = normalized
        token = trimmedToken
        SyncScheduler.syncNow(appContext)
        return true
    }
}
