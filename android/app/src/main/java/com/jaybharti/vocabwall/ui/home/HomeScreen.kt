package com.jaybharti.vocabwall.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.data.Settings
import com.jaybharti.vocabwall.rotation.Coverage
import com.jaybharti.vocabwall.rotation.TipFrequency
import com.jaybharti.vocabwall.ui.SetWallpaper
import com.jaybharti.vocabwall.ui.asRenderWord
import com.jaybharti.vocabwall.ui.components.ConnectionFields
import com.jaybharti.vocabwall.ui.components.Gap
import com.jaybharti.vocabwall.ui.components.Overline
import com.jaybharti.vocabwall.ui.components.PagePadding
import com.jaybharti.vocabwall.ui.components.PrimaryButton
import com.jaybharti.vocabwall.ui.components.SecondaryButton
import com.jaybharti.vocabwall.ui.components.SectionCard
import com.jaybharti.vocabwall.ui.components.SegmentedControl
import com.jaybharti.vocabwall.ui.components.VocabSnackbarHost
import com.jaybharti.vocabwall.ui.components.rememberIsWallpaperActive
import com.jaybharti.vocabwall.ui.preview.WallpaperPreview
import com.jaybharti.vocabwall.ui.relativeTime
import com.jaybharti.vocabwall.ui.theme.VocabColors
import com.jaybharti.vocabwall.ui.wordCount
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

private const val INTERVAL_MIN = 5
private const val INTERVAL_MAX = 120
private const val INTERVAL_STEP = 5
private const val FONT_MIN = 0.8f
private const val FONT_MAX = 1.3f
private const val FONT_STEP = 0.05f

@Composable
fun HomeScreen(
    onOpenWords: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: HomeViewModel = viewModel(),
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val coverage by viewModel.coverage.collectAsStateWithLifecycle()
    val wallpaperActive = rememberIsWallpaperActive()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { msg ->
            val result = snackbar.showSnackbar(
                message = msg.text,
                actionLabel = if (msg.undoKnownId != null) context.getString(R.string.ui_undo) else null,
                duration = SnackbarDuration.Short,
            )
            val undoId = msg.undoKnownId
            if (result == SnackbarResult.ActionPerformed && undoId != null) viewModel.undoKnown(undoId)
        }
    }

    HomeContent(
        settings = settings,
        preview = preview,
        syncing = syncing,
        wallpaperActive = wallpaperActive,
        snackbarHostState = snackbar,
        onPreviewTap = viewModel::onPreviewTap,
        onIntervalChange = viewModel::setIntervalMinutes,
        onFontScaleChange = viewModel::setFontScale,
        onTipsEveryChange = viewModel::setTipsEvery,
        coverage = coverage,
        onSetWallpaper = { SetWallpaper.launch(context) },
        onSyncNow = viewModel::syncNow,
        onMarkKnown = viewModel::markCurrentKnown,
        onOpenWords = onOpenWords,
        onOpenAbout = onOpenAbout,
        connectionFields = {
            ConnectionFields(
                form = viewModel.connection,
                extraAction = {
                    PrimaryButton(
                        onClick = viewModel::saveConnection,
                        enabled = viewModel.connection.hasInput && viewModel.connection.isDirty,
                    ) {
                        Text(stringResource(R.string.ui_save_connection), style = MaterialTheme.typography.labelLarge)
                    }
                },
            )
        },
    )
}

/**
 * Stateless Home / Settings screen. [connectionFields] is drawn inside the Connection card.
 * Used by [HomeScreen] and by UI screenshot tests.
 */
@Composable
internal fun HomeContent(
    settings: Settings,
    preview: PreviewState,
    syncing: Boolean,
    wallpaperActive: Boolean,
    onPreviewTap: () -> Unit,
    onIntervalChange: (Int) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onSetWallpaper: () -> Unit,
    onSyncNow: () -> Unit,
    onMarkKnown: () -> Unit,
    onOpenWords: () -> Unit,
    onOpenAbout: () -> Unit,
    connectionFields: @Composable () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    tickSyncStatus: Boolean = true,
    onTipsEveryChange: (Int) -> Unit = {},
    coverage: Coverage? = null,
) {
    val context = LocalContext.current
    val snackbar = snackbarHostState

    // Local slider state so dragging is smooth; persisted on every discrete step.
    var fontLocal by remember { mutableFloatStateOf(settings.fontScale) }
    var fontDragging by remember { mutableStateOf(false) }
    LaunchedEffect(settings.fontScale) { if (!fontDragging) fontLocal = settings.fontScale }

    Scaffold(
        containerColor = VocabColors.Black,
        contentColor = MaterialTheme.colorScheme.onSurface,
        snackbarHost = { VocabSnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PagePadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            // Header
            Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                Overline(stringResource(R.string.ui_home_overline))
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.ui_home_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // Live preview
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val renderWord = preview.word?.asRenderWord()
                WallpaperPreview(
                    word = renderWord,
                    fontScale = fontLocal,
                    ready = preview.loaded,
                    contentDescription = renderWord?.word
                        ?.let { stringResource(R.string.ui_preview_cd, it) }
                        ?: stringResource(R.string.ui_preview_empty_cd),
                    modifier = Modifier.fillMaxWidth(0.68f),
                    onClick = onPreviewTap,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.ui_preview_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (coverage != null && coverage.active > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = coverageText(coverage),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Wallpaper settings
            SectionCard {
                Overline(stringResource(R.string.ui_section_wallpaper))
                IntervalSlider(
                    minutes = settings.intervalMinutes,
                    onChange = onIntervalChange,
                )
                TipsSetting(everyN = settings.tipsEvery, onChange = onTipsEveryChange)
                LabeledSlider(
                    label = stringResource(R.string.ui_font_size),
                    valueLabel = stringResource(R.string.ui_font_value, (fontLocal * 100f).roundToInt()),
                    value = fontLocal,
                    range = FONT_MIN..FONT_MAX,
                    steps = ((FONT_MAX - FONT_MIN) / FONT_STEP).roundToInt() - 1,
                    onValueChange = { raw ->
                        fontDragging = true
                        val snapped = snapFont(raw)
                        if (snapped != fontLocal) {
                            fontLocal = snapped
                            onFontScaleChange(snapped)
                        }
                    },
                    onValueChangeFinished = {
                        fontDragging = false
                        onFontScaleChange(fontLocal)
                    },
                )
            }

            // Actions
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton(onClick = onSetWallpaper, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        imageVector = if (wallpaperActive) Icons.Outlined.CheckCircle else Icons.Outlined.Wallpaper,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ui_set_wallpaper), style = MaterialTheme.typography.labelLarge)
                }
                SecondaryButton(
                    onClick = onSyncNow,
                    enabled = !syncing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(if (syncing) R.string.ui_syncing else R.string.ui_sync_now),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                SyncStatusLine(settings = settings, syncing = syncing, tick = tickSyncStatus)
                SecondaryButton(
                    onClick = onMarkKnown,
                    enabled = preview.word != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ui_mark_known), style = MaterialTheme.typography.labelLarge)
                }
            }

            // Connection
            SectionCard {
                Overline(stringResource(R.string.ui_section_connection))
                connectionFields()
            }

            // Links
            SectionCard(contentPadding = PaddingValues(vertical = 4.dp), verticalSpacing = 0.dp) {
                LinkRow(
                    icon = Icons.Outlined.AutoStories,
                    label = stringResource(R.string.ui_link_words),
                    trailing = if (preview.loaded) wordCount(context, preview.totalCount) else null,
                    onClick = onOpenWords,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                LinkRow(
                    icon = Icons.Outlined.Info,
                    label = stringResource(R.string.ui_link_about),
                    trailing = null,
                    onClick = onOpenAbout,
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

/** "Read in last 24 h: 180 of 214 · full pass every ~1.3 days" (hours when a pass takes under a day). */
@Composable
private fun coverageText(c: Coverage): String {
    val read = stringResource(R.string.ui_coverage_read, c.readIn24h, c.active)
    val pass = c.passDays ?: return read
    return if (pass < 1.0) {
        stringResource(R.string.ui_coverage_pass_hours, read, (pass * 24.0).roundToInt().coerceAtLeast(1))
    } else {
        stringResource(R.string.ui_coverage_pass_days, read, String.format(Locale.getDefault(), "%.1f", pass))
    }
}

private fun snapFont(raw: Float): Float {
    val steps = ((raw - FONT_MIN) / FONT_STEP).roundToInt()
    val v = FONT_MIN + steps * FONT_STEP
    // Round to 2 decimals to avoid float drift such as 1.0500001.
    return ((v * 100f).roundToInt() / 100f).coerceIn(FONT_MIN, FONT_MAX)
}

@Composable
private fun IntervalSlider(minutes: Int, onChange: (Int) -> Unit) {
    var local by remember { mutableFloatStateOf(minutes.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(minutes) { if (!dragging) local = minutes.toFloat() }

    LabeledSlider(
        label = stringResource(R.string.ui_interval),
        valueLabel = stringResource(R.string.ui_interval_value, local.roundToInt()),
        value = local,
        range = INTERVAL_MIN.toFloat()..INTERVAL_MAX.toFloat(),
        steps = (INTERVAL_MAX - INTERVAL_MIN) / INTERVAL_STEP - 1,
        onValueChange = { raw ->
            dragging = true
            val snapped = (((raw / INTERVAL_STEP).roundToInt()) * INTERVAL_STEP).coerceIn(INTERVAL_MIN, INTERVAL_MAX)
            if (snapped.toFloat() != local) {
                local = snapped.toFloat()
                onChange(snapped)
            }
        },
        onValueChangeFinished = {
            dragging = false
            onChange(local.roundToInt())
        },
    )
}

/** Off / Even / 1 in 2 / 1 in 3 / 1 in 4 / 1 in 6: how often a tip replaces a word. */
@Composable
private fun TipsSetting(everyN: Int, onChange: (Int) -> Unit) {
    val options = TipFrequency.OPTIONS
    val labels = options.map { n ->
        when (n) {
            TipFrequency.OFF -> stringResource(R.string.ui_tips_off)
            TipFrequency.EVEN -> stringResource(R.string.ui_tips_even)
            else -> stringResource(R.string.ui_tips_every, n)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.ui_tips),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        SegmentedControl(
            options = labels,
            selectedIndex = options.indexOf(TipFrequency.sanitize(everyN)).coerceAtLeast(0),
            onSelect = { onChange(options[it]) },
        )
        Text(
            text = stringResource(R.string.ui_tips_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = VocabColors.White,
                activeTrackColor = VocabColors.White,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun SyncStatusLine(settings: Settings, syncing: Boolean, tick: Boolean) {
    val context = LocalContext.current
    // Re-evaluate "2 min ago" every 30 s while the screen is shown (off in UI screenshot tests).
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tick) {
        if (!tick) return@LaunchedEffect
        while (true) {
            delay(30_000L)
            now = System.currentTimeMillis()
        }
    }
    val text = when {
        syncing -> stringResource(R.string.ui_syncing)
        !settings.isConfigured -> stringResource(R.string.ui_not_configured)
        settings.lastSyncError != null -> {
            val err = settings.lastSyncError
            if (err.isNullOrBlank()) stringResource(R.string.ui_sync_failed_generic)
            else stringResource(R.string.ui_sync_failed, err)
        }
        settings.lastSyncAt <= 0L -> stringResource(R.string.ui_sync_never)
        else -> stringResource(
            R.string.ui_sync_status,
            relativeTime(context, settings.lastSyncAt, maxOf(now, System.currentTimeMillis())),
            wordCount(context, settings.lastSyncCount),
        )
    }
    val isError = !syncing && settings.isConfigured && settings.lastSyncError != null
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        modifier = Modifier.fillMaxWidth(),
        label = "sync-status",
    ) { value ->
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LinkRow(icon: ImageVector, label: String, trailing: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
