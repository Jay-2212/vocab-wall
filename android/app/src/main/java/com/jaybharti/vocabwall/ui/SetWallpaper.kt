package com.jaybharti.vocabwall.ui

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.wallpaper.VocabWallpaperService

/** Opens the system live-wallpaper preview for Vocab Wall, falling back to the generic chooser. */
object SetWallpaper {

    fun component(context: Context): ComponentName =
        ComponentName(context.applicationContext, VocabWallpaperService::class.java)

    fun launch(context: Context) {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component(context))
        val chooser = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
        if (context !is Activity) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // resolveActivity() needs <queries> on API 30+, so try the intents directly instead.
        if (tryStart(context, direct)) return
        if (tryStart(context, chooser)) return
        Toast.makeText(context, R.string.ui_wallpaper_picker_unavailable, Toast.LENGTH_LONG).show()
    }

    /** True when Vocab Wall is the current live wallpaper (home or lock). */
    fun isActive(context: Context): Boolean = try {
        WallpaperManager.getInstance(context).wallpaperInfo?.component == component(context)
    } catch (ignored: Exception) {
        false
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (ignored: ActivityNotFoundException) {
        false
    } catch (ignored: SecurityException) {
        false
    }
}
