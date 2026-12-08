package com.jaybharti.vocabwall

import android.app.Application
import android.content.Context
import android.os.Build
import com.jaybharti.vocabwall.sync.SyncScheduler

class VocabWallApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        SyncScheduler.schedulePeriodic(this)
        prewarmSettings()
    }

    /**
     * Opening EncryptedSharedPreferences touches the Android Keystore; start it off the main
     * thread so the first UI / wallpaper access rarely waits. Skipped under Robolectric.
     */
    private fun prewarmSettings() {
        if (Build.FINGERPRINT == "robolectric") return
        Thread({
            try {
                graph.settings
            } catch (e: Throwable) {
                // The first real access will retry and handle it.
            }
        }, "vocab-settings-init").start()
    }
}

val Context.appGraph: AppGraph
    get() = (applicationContext as VocabWallApp).graph
