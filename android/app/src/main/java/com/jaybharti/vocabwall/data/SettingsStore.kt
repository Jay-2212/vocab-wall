package com.jaybharti.vocabwall.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jaybharti.vocabwall.rotation.CycleState
import com.jaybharti.vocabwall.rotation.RotationState
import com.jaybharti.vocabwall.rotation.TipFrequency
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Immutable snapshot of the user's settings. [token] must never be logged or shown unmasked. */
data class Settings(
    val workerUrl: String = "",
    val token: String = "",
    val intervalMinutes: Int = DEFAULT_INTERVAL_MINUTES,
    val fontScale: Float = DEFAULT_FONT_SCALE,
    val onboardingDone: Boolean = false,
    val lastSyncAt: Long = 0L,
    val lastSyncCount: Int = 0,
    val lastSyncError: String? = null,
    val currentWordId: Long? = null,
    /** Every Nth item shown is a tip: 2, 3, 4 or 6; -1 = Even; 0 = tips off. See [TipFrequency]. */
    val tipsEvery: Int = TipFrequency.DEFAULT,
) {
    val isConfigured: Boolean get() = workerUrl.isNotBlank() && token.isNotBlank()

    /** Keeps the token out of accidental logs / crash reports. */
    override fun toString(): String =
        "Settings(workerUrl=$workerUrl, token=${if (token.isEmpty()) "<unset>" else "<redacted>"}, " +
            "intervalMinutes=$intervalMinutes, fontScale=$fontScale, onboardingDone=$onboardingDone, " +
            "lastSyncAt=$lastSyncAt, lastSyncCount=$lastSyncCount, lastSyncError=$lastSyncError, " +
            "currentWordId=$currentWordId, tipsEvery=$tipsEvery)"

    companion object {
        const val DEFAULT_INTERVAL_MINUTES = 10
        const val MIN_INTERVAL_MINUTES = 5
        const val MAX_INTERVAL_MINUTES = 120
        const val DEFAULT_FONT_SCALE = 1.0f
        const val MIN_FONT_SCALE = 0.8f
        const val MAX_FONT_SCALE = 1.3f
    }
}

/**
 * Worker URL and token live only in EncryptedSharedPreferences. Everything else is in plain
 * SharedPreferences. App UI and wallpaper engine run in the same process, so the in-memory
 * flows reach both.
 */
class SettingsStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val lock = Any()

    /** null if the Android Keystore is unusable even after a reset; then credentials stay in memory only. */
    private val secure: SharedPreferences? = createSecurePrefs(appContext)
    @Volatile private var memoryUrl: String = ""
    @Volatile private var memoryToken: String = ""

    private val plain: SharedPreferences =
        appContext.getSharedPreferences(PLAIN_PREFS, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSnapshot())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _changes = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** Emits after any `set*` call. */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    private val _rotateRequests = MutableSharedFlow<Long?>(
        replay = 0,
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /**
     * Emits when the UI asks the wallpaper to show the next item. The value is the id the UI wants
     * rotated away from, captured when the request is made (null = nothing was showing).
     */
    val rotateRequests: SharedFlow<Long?> = _rotateRequests.asSharedFlow()

    fun current(): Settings = settings.value

    // ---- connection (encrypted)

    fun setConnection(url: String, token: String) {
        val cleanUrl = url.trim()
        val cleanToken = token.trim()
        val prefs = secure
        if (prefs != null) {
            prefs.edit().putString(KEY_URL, cleanUrl).putString(KEY_TOKEN, cleanToken).apply()
        } else {
            memoryUrl = cleanUrl
            memoryToken = cleanToken
        }
        publish()
    }

    // ---- preferences (plain)

    fun setIntervalMinutes(v: Int) {
        val clamped = v.coerceIn(Settings.MIN_INTERVAL_MINUTES, Settings.MAX_INTERVAL_MINUTES)
        plain.edit().putInt(KEY_INTERVAL, clamped).apply()
        publish()
    }

    fun setFontScale(v: Float) {
        val safe = if (v.isNaN()) Settings.DEFAULT_FONT_SCALE else v
        val clamped = safe.coerceIn(Settings.MIN_FONT_SCALE, Settings.MAX_FONT_SCALE)
        plain.edit().putFloat(KEY_FONT_SCALE, clamped).apply()
        publish()
    }

    fun setTipsEvery(v: Int) {
        plain.edit().putInt(KEY_TIPS_EVERY, TipFrequency.sanitize(v)).apply()
        publish()
    }

    fun setOnboardingDone(v: Boolean) {
        plain.edit().putBoolean(KEY_ONBOARDING_DONE, v).apply()
        publish()
    }

    fun setCurrentWordId(id: Long?) {
        val editor = plain.edit()
        if (id == null) editor.remove(KEY_CURRENT_WORD_ID) else editor.putLong(KEY_CURRENT_WORD_ID, id)
        editor.apply()
        publish()
    }

    fun setLastSync(at: Long, count: Int, error: String?) {
        val editor = plain.edit().putLong(KEY_LAST_SYNC_AT, at).putInt(KEY_LAST_SYNC_COUNT, count)
        if (error == null) editor.remove(KEY_LAST_SYNC_ERROR) else editor.putString(KEY_LAST_SYNC_ERROR, error)
        editor.apply()
        publish()
    }

    // ---- rotation state (engine-internal; does not emit on [changes])

    fun loadCycleState(): CycleState = CycleState(
        cycleIndex = plain.getInt(KEY_CYCLE_INDEX, 0),
        remaining = parseIds(plain.getString(KEY_CYCLE_REMAINING, null)),
        lastId = if (plain.contains(KEY_CYCLE_LAST_ID)) plain.getLong(KEY_CYCLE_LAST_ID, 0L) else null,
        cycleIds = parseIds(plain.getString(KEY_CYCLE_IDS, null)),
    )

    fun saveCycleState(state: CycleState) {
        val editor = plain.edit()
        putWordCycle(editor, state)
        editor.apply()
    }

    private fun putWordCycle(editor: SharedPreferences.Editor, state: CycleState) {
        editor
            .putInt(KEY_CYCLE_INDEX, state.cycleIndex)
            .putString(KEY_CYCLE_REMAINING, state.remaining.joinToString(","))
            .putString(KEY_CYCLE_IDS, state.cycleIds.joinToString(","))
        val last = state.lastId
        if (last == null) editor.remove(KEY_CYCLE_LAST_ID) else editor.putLong(KEY_CYCLE_LAST_ID, last)
    }

    fun loadRotationState(): RotationState = RotationState(
        words = loadCycleState(),
        tips = CycleState(
            cycleIndex = plain.getInt(KEY_TIP_CYCLE_INDEX, 0),
            remaining = parseIds(plain.getString(KEY_TIP_CYCLE_REMAINING, null)),
            lastId = if (plain.contains(KEY_TIP_CYCLE_LAST_ID)) plain.getLong(KEY_TIP_CYCLE_LAST_ID, 0L) else null,
            cycleIds = parseIds(plain.getString(KEY_TIP_CYCLE_IDS, null)),
        ),
        sinceTip = plain.getInt(KEY_SINCE_TIP, 0),
    )

    /** Writes the word cycle, tip cycle and tip counter in one editor, so a kill can't leave them out of step. */
    fun saveRotationState(state: RotationState) {
        val tips = state.tips
        val editor = plain.edit()
        putWordCycle(editor, state.words)
        editor
            .putInt(KEY_TIP_CYCLE_INDEX, tips.cycleIndex)
            .putString(KEY_TIP_CYCLE_REMAINING, tips.remaining.joinToString(","))
            .putString(KEY_TIP_CYCLE_IDS, tips.cycleIds.joinToString(","))
            .putInt(KEY_SINCE_TIP, state.sinceTip)
        val last = tips.lastId
        if (last == null) editor.remove(KEY_TIP_CYCLE_LAST_ID) else editor.putLong(KEY_TIP_CYCLE_LAST_ID, last)
        editor.apply()
    }

    /** Epoch ms of the last wallpaper rotation. */
    var lastRotationAt: Long
        get() = plain.getLong(KEY_LAST_ROTATION_AT, 0L)
        set(value) {
            plain.edit().putLong(KEY_LAST_ROTATION_AT, value).apply()
        }

    /**
     * Asks the wallpaper to rotate away from [awayFromId] (default: the item showing now). Every engine
     * drops the request if that item is no longer the current one, so a request after "Mark known"
     * (the engine has already replaced the known item) or one delivered to both the home and the
     * lock-screen engine rotates only once.
     */
    fun requestRotate(awayFromId: Long? = current().currentWordId) {
        _rotateRequests.tryEmit(awayFromId)
    }

    // ---- internals

    private fun publish() {
        synchronized(lock) {
            _settings.value = readSnapshot()
        }
        _changes.tryEmit(Unit)
    }

    private fun readSnapshot(): Settings {
        val prefs = secure
        val url = if (prefs != null) safeGetString(prefs, KEY_URL) else memoryUrl
        val token = if (prefs != null) safeGetString(prefs, KEY_TOKEN) else memoryToken
        val fontScale = plain.getFloat(KEY_FONT_SCALE, Settings.DEFAULT_FONT_SCALE)
        return Settings(
            workerUrl = url,
            token = token,
            intervalMinutes = plain.getInt(KEY_INTERVAL, Settings.DEFAULT_INTERVAL_MINUTES)
                .coerceIn(Settings.MIN_INTERVAL_MINUTES, Settings.MAX_INTERVAL_MINUTES),
            fontScale = (if (fontScale.isNaN()) Settings.DEFAULT_FONT_SCALE else fontScale)
                .coerceIn(Settings.MIN_FONT_SCALE, Settings.MAX_FONT_SCALE),
            onboardingDone = plain.getBoolean(KEY_ONBOARDING_DONE, false),
            lastSyncAt = plain.getLong(KEY_LAST_SYNC_AT, 0L),
            lastSyncCount = plain.getInt(KEY_LAST_SYNC_COUNT, 0),
            lastSyncError = plain.getString(KEY_LAST_SYNC_ERROR, null),
            currentWordId = if (plain.contains(KEY_CURRENT_WORD_ID)) plain.getLong(KEY_CURRENT_WORD_ID, 0L) else null,
            tipsEvery = TipFrequency.sanitize(plain.getInt(KEY_TIPS_EVERY, TipFrequency.DEFAULT)),
        )
    }

    /** A value that can't be decrypted reads as empty rather than crashing. */
    private fun safeGetString(prefs: SharedPreferences, key: String): String =
        try {
            prefs.getString(key, "") ?: ""
        } catch (e: Exception) {
            ""
        }

    private fun parseIds(raw: String?): List<Long> =
        if (raw.isNullOrBlank()) emptyList()
        else raw.split(',').mapNotNull { it.trim().toLongOrNull() }

    private companion object {
        const val SECURE_PREFS = "vocab_wall_secure"
        const val PLAIN_PREFS = "vocab_wall_prefs"

        const val KEY_URL = "worker_url"
        const val KEY_TOKEN = "token"
        const val KEY_INTERVAL = "interval_minutes"
        const val KEY_FONT_SCALE = "font_scale"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_LAST_SYNC_AT = "last_sync_at"
        const val KEY_LAST_SYNC_COUNT = "last_sync_count"
        const val KEY_LAST_SYNC_ERROR = "last_sync_error"
        const val KEY_CURRENT_WORD_ID = "current_word_id"
        const val KEY_CYCLE_INDEX = "cycle_index"
        const val KEY_CYCLE_REMAINING = "cycle_remaining"
        const val KEY_CYCLE_IDS = "cycle_ids"
        const val KEY_CYCLE_LAST_ID = "cycle_last_id"
        const val KEY_LAST_ROTATION_AT = "last_rotation_at"
        const val KEY_TIPS_EVERY = "tips_every"
        const val KEY_TIP_CYCLE_INDEX = "tip_cycle_index"
        const val KEY_TIP_CYCLE_REMAINING = "tip_cycle_remaining"
        const val KEY_TIP_CYCLE_IDS = "tip_cycle_ids"
        const val KEY_TIP_CYCLE_LAST_ID = "tip_cycle_last_id"
        const val KEY_SINCE_TIP = "since_tip"

        /** If the keystore entry is corrupt, delete the prefs file and try once more. */
        fun createSecurePrefs(context: Context): SharedPreferences? =
            try {
                buildEncryptedPrefs(context)
            } catch (first: Exception) {
                try {
                    context.deleteSharedPreferences(SECURE_PREFS)
                    buildEncryptedPrefs(context)
                } catch (second: Exception) {
                    null
                }
            }

        fun buildEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}
