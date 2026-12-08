package com.jaybharti.vocabwall.ui.preview

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.jaybharti.vocabwall.render.RenderWord
import com.jaybharti.vocabwall.render.Typefaces
import com.jaybharti.vocabwall.render.WallpaperRenderer
import com.jaybharti.vocabwall.ui.theme.VocabColors
import com.jaybharti.vocabwall.ui.theme.VocabMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Phone aspect used by the preview frame (S24 Ultra 1440 × 3120 = 9 : 19.5). */
const val PHONE_ASPECT = 9f / 19.5f

/** Cap for preview bitmaps: about half the S24 Ultra width, so previews stay crisp but light. */
private const val MAX_PREVIEW_WIDTH_PX = 720

/**
 * Renders previews off the main thread with the same [WallpaperRenderer] the wallpaper uses.
 * A mutex serialises access because the renderer caches layouts internally.
 */
internal object PreviewRendering {
    private val mutex = Mutex()
    @Volatile private var renderer: WallpaperRenderer? = null

    private fun rendererFor(context: Context): WallpaperRenderer =
        renderer ?: synchronized(this) {
            renderer ?: WallpaperRenderer(Typefaces.get(context.applicationContext)).also { renderer = it }
        }

    suspend fun render(context: Context, word: RenderWord?, fontScale: Float, width: Int, height: Int): Bitmap =
        withContext(Dispatchers.Default) {
            mutex.withLock { rendererFor(context).renderBitmap(width, height, word, fontScale) }
        }

    /** Renders on the calling thread. Only for [LocalPreviewSync] (UI screenshot tests). */
    fun renderNow(context: Context, word: RenderWord?, fontScale: Float, width: Int, height: Int): Bitmap =
        rendererFor(context).renderBitmap(width, height, word, fontScale)
}

/**
 * Test-only switch. When true, [WallpaperPreview] renders its bitmap synchronously during composition
 * and skips the word-change fade, so Robolectric screenshot tests need no background threads or
 * animation frames. The app never provides it, so the default (false) keeps the async render.
 */
internal val LocalPreviewSync = staticCompositionLocalOf { false }

/**
 * Phone-shaped live preview (9 : 19.5, 32 dp corners, 1 dp outline) of the wallpaper renderer.
 * Word changes use the wallpaper's fade: out over 250 ms, then in over 350 ms (ease-out cubic).
 *
 * @param word the word to show; null shows the renderer's empty state.
 * @param ready false while data is still loading (shows a plain black frame instead of the empty state).
 */
@Composable
fun WallpaperPreview(
    word: RenderWord?,
    fontScale: Float,
    contentDescription: String,
    modifier: Modifier = Modifier,
    ready: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(32.dp)
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val interaction = remember { MutableInteractionSource() }

    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .aspectRatio(PHONE_ASPECT)
            .clip(shape)
            .background(VocabColors.Black)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .onSizeChanged { sizePx = it }
            .then(clickModifier)
            .semantics(mergeDescendants = true) { this.contentDescription = contentDescription },
    ) {
        if (LocalPreviewSync.current) {
            // Test path: static frame, no fade, no background render.
            if (ready) {
                PreviewBitmapSync(word = word, fontScale = fontScale, frameSize = sizePx)
            } else {
                Box(Modifier.fillMaxSize())
            }
        } else {
            AnimatedContent(
                targetState = PreviewKey(word, ready),
                transitionSpec = {
                    fadeIn(
                        animationSpec = tween(
                            durationMillis = VocabMotion.FADE_IN_MS,
                            delayMillis = VocabMotion.FADE_OUT_MS,
                            easing = VocabMotion.EaseOutCubic,
                        ),
                    ) togetherWith fadeOut(
                        animationSpec = tween(durationMillis = VocabMotion.FADE_OUT_MS, easing = LinearEasing),
                    )
                },
                label = "wallpaper-preview",
            ) { key ->
                if (key.ready) {
                    PreviewBitmap(word = key.word, fontScale = fontScale, frameSize = sizePx)
                } else {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
    }
}

private data class PreviewKey(val word: RenderWord?, val ready: Boolean)

@Composable
private fun PreviewBitmap(word: RenderWord?, fontScale: Float, frameSize: IntSize) {
    val context = LocalContext.current
    // Render at the frame's on-screen size (capped) so the type stays sharp; keep the aspect exact.
    val targetW = frameSize.width.coerceAtMost(MAX_PREVIEW_WIDTH_PX)
    val targetH = if (targetW > 0) (targetW / PHONE_ASPECT).roundToInt() else 0

    val image by produceState<ImageBitmap?>(initialValue = null, word, fontScale, targetW, targetH) {
        if (targetW <= 0 || targetH <= 0) return@produceState
        value = try {
            PreviewRendering.render(context, word, fontScale, targetW, targetH).asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep whatever was showing; a failed preview must never crash the app.
            value
        }
    }

    PreviewImage(image)
}

/** Same output as [PreviewBitmap], rendered on the composition thread (see [LocalPreviewSync]). */
@Composable
private fun PreviewBitmapSync(word: RenderWord?, fontScale: Float, frameSize: IntSize) {
    val context = LocalContext.current
    val targetW = frameSize.width.coerceAtMost(MAX_PREVIEW_WIDTH_PX)
    val targetH = if (targetW > 0) (targetW / PHONE_ASPECT).roundToInt() else 0

    val image = remember(word, fontScale, targetW, targetH) {
        if (targetW <= 0 || targetH <= 0) {
            null
        } else {
            try {
                PreviewRendering.renderNow(context, word, fontScale, targetW, targetH).asImageBitmap()
            } catch (e: Exception) {
                null
            }
        }
    }

    PreviewImage(image)
}

@Composable
private fun PreviewImage(image: ImageBitmap?) {
    Box(Modifier.fillMaxSize()) {
        image?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
            )
        }
    }
}
