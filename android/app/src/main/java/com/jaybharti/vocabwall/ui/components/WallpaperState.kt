package com.jaybharti.vocabwall.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jaybharti.vocabwall.ui.SetWallpaper

/** Whether Vocab Wall is the active live wallpaper, re-checked every time the screen resumes. */
@Composable
fun rememberIsWallpaperActive(): Boolean {
    val context: Context = LocalContext.current
    var active by remember { mutableStateOf(SetWallpaper.isActive(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        active = SetWallpaper.isActive(context)
    }
    return active
}
