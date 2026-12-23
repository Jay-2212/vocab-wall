package com.jaybharti.vocabwall

import android.content.Context
import com.jaybharti.vocabwall.data.AppDatabase
import com.jaybharti.vocabwall.data.ExposureRecorder
import com.jaybharti.vocabwall.data.SettingsStore
import com.jaybharti.vocabwall.data.VocabApi
import com.jaybharti.vocabwall.data.WordRepository

/**
 * Manual DI for the process. Members are created lazily so app start stays cheap and test
 * environments that never touch them (e.g. renderer tests) don't need a keystore or database.
 */
class AppGraph(val context: Context) {
    private val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val settings: SettingsStore by lazy { SettingsStore(appContext) }
    val api: VocabApi by lazy { VocabApi(settings) }
    val repository: WordRepository by lazy { WordRepository(database.wordDao(), api, settings) }

    /** Impression log: what was on screen and for how long. One per process, shared by all engines. */
    val exposure: ExposureRecorder by lazy { ExposureRecorder(appContext, { database }, api, settings) }
}
