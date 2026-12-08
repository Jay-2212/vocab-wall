package com.jaybharti.vocabwall.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.render.RenderWord
import com.jaybharti.vocabwall.render.SampleWords
import com.jaybharti.vocabwall.ui.SetWallpaper
import com.jaybharti.vocabwall.ui.components.ConnectionFields
import com.jaybharti.vocabwall.ui.components.Gap
import com.jaybharti.vocabwall.ui.components.Overline
import com.jaybharti.vocabwall.ui.components.PageDots
import com.jaybharti.vocabwall.ui.components.PagePadding
import com.jaybharti.vocabwall.ui.components.PrimaryButton
import com.jaybharti.vocabwall.ui.components.rememberIsWallpaperActive
import com.jaybharti.vocabwall.ui.preview.LocalPreviewSync
import com.jaybharti.vocabwall.ui.preview.WallpaperPreview
import com.jaybharti.vocabwall.ui.theme.VocabColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PAGE_COUNT = 3
internal const val PAGE_HERO = 0
internal const val PAGE_CONNECT = 1
internal const val PAGE_WALLPAPER = 2

/** Time each sample word stays on the hero preview before fading to the next. */
private const val SAMPLE_DWELL_MS = 3_400L

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = viewModel(),
) {
    OnboardingContent(
        connectionFields = { ConnectionFields(form = viewModel.connection) },
        onSaveConnection = { onSaved -> viewModel.saveConnection(onSaved) },
        onDone = { viewModel.finish(onFinished) },
    )
}

/**
 * Stateless onboarding pager. [connectionFields] fills the connect page; [onSaveConnection] gets a callback
 * that advances to the wallpaper page once saving succeeds. [initialPage] and [animateSamples] exist for
 * UI screenshot tests (start on a given page; keep the hero preview on its first sample word).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun OnboardingContent(
    connectionFields: @Composable () -> Unit,
    onSaveConnection: (onSaved: () -> Unit) -> Unit,
    onDone: () -> Unit,
    initialPage: Int = PAGE_HERO,
    animateSamples: Boolean = true,
) {
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val page = pagerState.currentPage

    fun goTo(target: Int) {
        focus.clearFocus()
        scope.launch { pagerState.animateScrollToPage(target) }
    }

    BackHandler(enabled = page > PAGE_HERO) { goTo(page - 1) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VocabColors.Black)
            .safeDrawingPadding(),
    ) {
        // Top row: Skip (jumps past the connect step).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(visible = page < PAGE_WALLPAPER, enter = fadeIn(), exit = fadeOut()) {
                TextButton(onClick = { goTo(PAGE_WALLPAPER) }) {
                    Text(
                        stringResource(R.string.ui_skip),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { index ->
            when (index) {
                PAGE_HERO -> HeroPage(active = animateSamples && !LocalPreviewSync.current && page == PAGE_HERO)
                PAGE_CONNECT -> ConnectPage(connectionFields)
                else -> WallpaperPage()
            }
        }

        // Bottom bar: Back · dots · Next/Done.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PagePadding, vertical = 16.dp),
        ) {
            // Fully qualified: inside this Box the ColumnScope overload would otherwise be picked.
            androidx.compose.animation.AnimatedVisibility(
                visible = page > PAGE_HERO,
                modifier = Modifier.align(Alignment.CenterStart),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                TextButton(onClick = { goTo(page - 1) }) {
                    Text(
                        stringResource(R.string.ui_back),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            PageDots(
                count = PAGE_COUNT,
                current = page,
                contentDescription = stringResource(R.string.ui_onb_page_cd, page + 1, PAGE_COUNT),
                modifier = Modifier.align(Alignment.Center),
            )

            PrimaryButton(
                onClick = {
                    focus.clearFocus()
                    when (page) {
                        PAGE_HERO -> goTo(PAGE_CONNECT)
                        PAGE_CONNECT -> onSaveConnection { goTo(PAGE_WALLPAPER) }
                        else -> onDone()
                    }
                },
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Text(
                    stringResource(if (page == PAGE_WALLPAPER) R.string.ui_done else R.string.ui_next),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun HeroPage(active: Boolean) {
    val samples: List<RenderWord> = remember { SampleWords.all }
    var index by remember { mutableIntStateOf(0) }

    LaunchedEffect(active, samples.size) {
        if (!active || samples.size < 2) return@LaunchedEffect
        while (true) {
            delay(SAMPLE_DWELL_MS)
            index = (index + 1) % samples.size
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = PagePadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WallpaperPreview(
            word = samples.getOrNull(index),
            fontScale = 1f,
            contentDescription = samples.getOrNull(index)?.word
                ?.let { stringResource(R.string.ui_preview_cd, it) }
                ?: stringResource(R.string.ui_preview_empty_cd),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
        )
        Spacer(Modifier.height(28.dp))
        Text(
            text = stringResource(R.string.ui_onb_hero_title),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.ui_onb_hero_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ConnectPage(connectionFields: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PagePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        Spacer(Modifier.height(24.dp))
        Overline(stringResource(R.string.ui_onb_connect_overline))
        Text(
            text = stringResource(R.string.ui_onb_connect_title),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.ui_onb_connect_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        connectionFields()
    }
}

@Composable
private fun WallpaperPage() {
    val context = LocalContext.current
    val active = rememberIsWallpaperActive()
    val sample = remember { SampleWords.all.firstOrNull() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = PagePadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WallpaperPreview(
            word = sample,
            fontScale = 1f,
            contentDescription = sample?.word
                ?.let { stringResource(R.string.ui_preview_cd, it) }
                ?: stringResource(R.string.ui_preview_empty_cd),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
        Overline(stringResource(R.string.ui_onb_wallpaper_overline))
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.ui_onb_wallpaper_title),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.ui_onb_wallpaper_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        if (active) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = VocabColors.White,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.ui_wallpaper_active),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            PrimaryButton(onClick = { SetWallpaper.launch(context) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ui_set_wallpaper), style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
